package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * The server's figures (see {@link PerformanceController.Performance}), sampled on a schedule whether or not anyone
 * is looking, so the Performance page and the admin Metrics tab can chart the recent past as soon as they open.
 * <p>
 * Kept in memory, so it starts over when the app restarts (and while Render's free plan has the app asleep, there is
 * nothing to sample).
 */
@Component
public class ServerHistory {

	private final MeterRegistry meters;
	private final Clock clock;
	private final int capacity;
	private final Instant startedAt;
	/** Oldest first. Guarded by itself. */
	private final Deque<PerformanceController.Performance> samples = new ArrayDeque<>();

	@Autowired
	public ServerHistory(MeterRegistry meters,
			@Value("${monitoring.history.interval:1m}") Duration interval,
			@Value("${monitoring.history.window:24h}") Duration window) {
		this(meters, Clock.systemUTC(), interval, window);
	}

	ServerHistory(MeterRegistry meters, Clock clock, Duration interval, Duration window) {
		this.meters = meters;
		this.clock = clock;
		this.capacity = Math.max(1, (int) (window.toMillis() / interval.toMillis()));
		this.startedAt = clock.instant();
	}

	/** When this history began: a different value means the app restarted and older samples are gone. */
	public Instant startedAt() {
		return startedAt;
	}

	/** The figures right now, without recording them. */
	public PerformanceController.Performance now() {
		return new PerformanceController.Performance(clock.instant(), MetricsController.jvm(meters),
				MetricsController.database(meters));
	}

	@Scheduled(fixedRateString = "${monitoring.history.interval:1m}")
	public void sample() {
		PerformanceController.Performance sample = now();
		synchronized (samples) {
			samples.addLast(sample);
			while (samples.size() > capacity) {
				samples.removeFirst();
			}
		}
	}

	/** The samples taken after {@code since}, or all of them when it is null; oldest first. */
	public List<PerformanceController.Performance> since(@Nullable Instant since) {
		synchronized (samples) {
			return samples.stream().filter(s -> since == null || s.at().isAfter(since)).toList();
		}
	}
}
