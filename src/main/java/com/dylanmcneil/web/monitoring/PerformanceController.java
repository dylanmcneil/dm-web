package com.dylanmcneil.web.monitoring;

import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * The public Performance page: how hard the server has been working recently. Only machine figures (memory, CPU,
 * threads, garbage collection, database connections), nothing about visitors, requests, errors or the app's
 * endpoints, which stay on the admin Metrics tab. The admin Metrics tab charts these too.
 * <p>
 * The figures are sampled once a minute in the background (see {@link ServerHistory}), so a page opening now can
 * chart the last day. It then polls every few seconds with {@code since} set to its newest sample's {@code at}, for
 * the figures now and any newer samples. Being polled that often, this is left out of the access log and request
 * metrics.
 */
@RestController
public class PerformanceController {

	private final ServerHistory history;

	public PerformanceController(ServerHistory history) {
		this.history = history;
	}

	@GetMapping("/api/performance")
	public ResponseEntity<History> performance(@RequestParam(required = false) @Nullable Instant since) {
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.body(new History(history.now(), history.startedAt(), history.since(since)));
	}

	/**
	 * {@code now} is the figures at this moment, for the page's live values; {@code samples} are the ones taken in
	 * the background, oldest first, for its lines. A {@code startedAt} that differs from the one a page saw before
	 * means the app restarted: the page should drop what it has, and {@code samples} is then the new run's whole
	 * history, since all of it is newer than the page's {@code since}.
	 */
	public record History(Performance now, Instant startedAt, List<Performance> samples) {
	}

	/** {@code database} is null without a connection pool. */
	public record Performance(Instant at, MetricsController.Jvm jvm, MetricsController.@Nullable Pool database) {
	}
}
