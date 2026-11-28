package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.search.Search;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The admin Metrics tab: a summary of the meters the app keeps in memory, since it last started. The same meters go
 * to an OTLP backend when one is configured (see application.properties), which keeps their history.
 * <p>
 * Admin only, like everything under /api/admin (see SecurityConfig).
 */
@RestController
public class MetricsController {

	/** Most endpoints listed, busiest first. */
	static final int TOP_ENDPOINTS = 12;

	private final MeterRegistry meters;
	private final Clock clock;

	public MetricsController(MeterRegistry meters) {
		this.meters = meters;
		this.clock = Clock.systemUTC();
	}

	@GetMapping("/api/admin/metrics")
	public Snapshot metrics() {
		return new Snapshot(clock.instant(), uptimeSeconds(), jvm(meters),
				http("http.server.requests", t -> t.getId().getTag("method") + " " + uri(t)),
				http("http.client.requests",
						t -> t.getId().getTag("method") + " " + t.getId().getTag("client.name") + uri(t)),
				database(meters), site(), market());
	}

	/**
	 * A time gauge's plain value is in the registry's base time unit, which is seconds in memory but milliseconds
	 * once OTLP export is on, so ask for seconds.
	 */
	private @Nullable Double uptimeSeconds() {
		TimeGauge uptime = meters.find("process.uptime").timeGauge();
		return uptime == null ? null : uptime.value(TimeUnit.SECONDS);
	}

	/** Totals over every timer of one HTTP metric, and its busiest endpoints. */
	private Http http(String metric, Function<Timer, String> name) {
		List<Endpoint> all = endpoints(metric, name);
		return new Http(all.stream().mapToLong(Endpoint::count).sum(),
				all.stream().mapToLong(Endpoint::serverErrors).sum(),
				all.stream().mapToLong(Endpoint::clientErrors).sum(),
				all.stream().limit(TOP_ENDPOINTS).toList());
	}

	/** Also on the public Performance page (see PerformanceController). */
	static Jvm jvm(MeterRegistry meters) {
		Collection<Timer> gcPauses = meters.find("jvm.gc.pause").timers();
		return new Jvm(
				sum(meters.find("jvm.memory.used").tag("area", "heap").gauges()),
				sum(meters.find("jvm.memory.max").tag("area", "heap").gauges()),
				// Not Micrometer's process.cpu.usage, which reads 0 on Render (see CpuUsage)
				gauge(meters.find(CpuUsage.USAGE)),
				gauge(meters.find(CpuUsage.CPUS)),
				gauge(meters.find("jvm.threads.live")),
				gcPauses.stream().mapToLong(Timer::count).sum(),
				gcPauses.stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum());
	}

	/** Null without a connection pool. Also on the public Performance page. */
	static @Nullable Pool database(MeterRegistry meters) {
		Double max = gauge(meters.find("hikaricp.connections.max"));
		if (max == null) {
			return null;
		}
		return new Pool(gauge(meters.find("hikaricp.connections.active")),
				gauge(meters.find("hikaricp.connections.idle")),
				gauge(meters.find("hikaricp.connections.pending")), max);
	}

	private Site site() {
		return new Site(
				count(meters.find("logback.events").tag("level", "warn")),
				count(meters.find("logback.events").tag("level", "error")),
				byTag("site.logins", "outcome"),
				byTag("site.guestbook.posts", "outcome"),
				gauge(meters.find("site.access_log.queued")),
				count(meters.find("site.access_log.dropped")),
				count(meters.find("site.access_log.save_failures")));
	}

	/** Null when the market is off. */
	private @Nullable Market market() {
		Double subscribers = gauge(meters.find("site.market.stream.subscribers"));
		if (subscribers == null) {
			return null;
		}
		return new Market(byTag("site.market.trades.published", "result"),
				byTag("site.market.trades.consumed", "outcome"), subscribers,
				count(meters.find("site.market.stream.rejected")), gauge(meters.find("site.market.last_trade.age")));
	}

	/**
	 * Every timer of one HTTP metric, merged across status codes into one row per {@code name} (method and URI
	 * template), busiest first.
	 */
	private List<Endpoint> endpoints(String metric, Function<Timer, String> name) {
		Map<String, List<Timer>> grouped = meters.find(metric).timers().stream()
				.collect(Collectors.groupingBy(name, LinkedHashMap::new, Collectors.toList()));
		return grouped.entrySet().stream()
				.map(e -> endpoint(e.getKey(), e.getValue()))
				.sorted(Comparator.comparingLong(Endpoint::count).reversed().thenComparing(Endpoint::name))
				.toList();
	}

	private static Endpoint endpoint(String name, List<Timer> timers) {
		long count = 0;
		long serverErrors = 0;
		long clientErrors = 0;
		double totalMs = 0;
		double maxMs = 0;
		for (Timer t : timers) {
			count += t.count();
			totalMs += t.totalTime(TimeUnit.MILLISECONDS);
			maxMs = Math.max(maxMs, t.max(TimeUnit.MILLISECONDS));
			String outcome = String.valueOf(t.getId().getTag("outcome"));
			if (outcome.equals("SERVER_ERROR")) {
				serverErrors += t.count();
			} else if (outcome.equals("CLIENT_ERROR")) {
				clientErrors += t.count();
			}
		}
		return new Endpoint(name, count, serverErrors, clientErrors, count == 0 ? 0 : totalMs / count, maxMs);
	}

	private static String uri(Timer timer) {
		String uri = timer.getId().getTag("uri");
		return uri == null ? "" : uri;
	}

	/** Each value of {@code tag} on the counter {@code name}, and its count. */
	private Map<String, Double> byTag(String name, String tag) {
		Map<String, Double> counts = new LinkedHashMap<>();
		for (Counter c : meters.find(name).counters()) {
			counts.merge(String.valueOf(c.getId().getTag(tag)), c.count(), Double::sum);
		}
		return counts;
	}

	private static double count(Search search) {
		return search.counters().stream().mapToDouble(Counter::count).sum();
	}

	/** The gauge's value, or null if there is no such gauge or it has no value (NaN), which JSON cannot carry. */
	private static @Nullable Double gauge(Search search) {
		Gauge gauge = search.gauge();
		return gauge == null || Double.isNaN(gauge.value()) ? null : gauge.value();
	}

	/** The sum of the gauges' non-negative values (memory pools report -1 for "no limit"). */
	private static double sum(Collection<? extends Meter> gauges) {
		return gauges.stream().mapToDouble(g -> ((Gauge) g).value()).filter(v -> v >= 0).sum();
	}

	/** Counts are since the app started ({@code uptimeSeconds} ago). A null gauge is one with no value. */
	public record Snapshot(Instant at, @Nullable Double uptimeSeconds, Jvm jvm, Http server, Http client,
			@Nullable Pool database, Site site, @Nullable Market market) {
	}

	/**
	 * Memory in bytes. {@code processCpu} is the share of the {@code cpus} the app may use (its container's limit,
	 * e.g. 0.1), from 0 to 1, over the last few seconds.
	 */
	public record Jvm(double heapUsed, double heapMax, @Nullable Double processCpu, @Nullable Double cpus,
			@Nullable Double threads,
			long gcPauses, double gcPauseMs) {
	}

	/**
	 * Requests the site served ({@code server}) or made, to GitHub ({@code client}): totals, and the
	 * {@link #TOP_ENDPOINTS} busiest endpoints.
	 */
	public record Http(long requests, long serverErrors, long clientErrors, List<Endpoint> endpoints) {
	}

	/** {@code maxMs} is the slowest in the last couple of minutes, not since startup. */
	public record Endpoint(String name, long count, long serverErrors, long clientErrors, double meanMs,
			double maxMs) {
	}

	public record Pool(@Nullable Double active, @Nullable Double idle, @Nullable Double pending, double max) {
	}

	public record Site(double logWarnings, double logErrors, Map<String, Double> logins,
			Map<String, Double> guestbook, @Nullable Double accessLogQueued, double accessLogDropped,
			double accessLogSaveFailures) {
	}

	/** {@code lastTradeAgeSeconds} is null before the first trade. */
	public record Market(Map<String, Double> published, Map<String, Double> consumed, @Nullable Double subscribers,
			double rejectedStreams, @Nullable Double lastTradeAgeSeconds) {
	}
}
