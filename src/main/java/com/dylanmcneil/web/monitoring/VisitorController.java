package com.dylanmcneil.web.monitoring;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * The admin Visitors and Journeys tabs: who has been using the site, where they came from, and the path each visit
 * took through it. Admin only.
 */
@RestController
@RequestMapping("/api/admin")
public class VisitorController {

	static final int MAX_DAYS = 90;
	static final int TOP = 15;
	static final int VISITORS = 50;
	static final int PAGE = 100;
	static final int JOURNEYS = 100;
	/** The most of one visit's requests shown: its latest. */
	static final int JOURNEY_STEPS = 1000;

	private final AccessLogRepository accessLog;
	private final AccessRecorder recorder;
	private final Clock clock;

	@Autowired
	public VisitorController(AccessLogRepository accessLog, AccessRecorder recorder) {
		this(accessLog, recorder, Clock.systemUTC());
	}

	VisitorController(AccessLogRepository accessLog, AccessRecorder recorder, Clock clock) {
		this.accessLog = accessLog;
		this.recorder = recorder;
		this.clock = clock;
	}

	/** Totals and top lists for the last {@code days} days (1 to 90). */
	@GetMapping("/visitors")
	public Summary visitors(@RequestParam(defaultValue = "7") int days) {
		// Show requests made up to now, not up to the last scheduled flush
		recorder.flush();
		int span = Math.clamp(days, 1, MAX_DAYS);
		OffsetDateTime since = OffsetDateTime.now(clock).minusDays(span);
		return new Summary(span, accessLog.countByAtAfter(since), accessLog.countVisitorsSince(since),
				accessLog.visitors(since, Limit.of(VISITORS)), accessLog.topPaths(since, Limit.of(TOP)),
				accessLog.topReferers(since, Limit.of(TOP)), accessLog.topCountries(since, Limit.of(TOP)));
	}

	/**
	 * Individual requests, newest first, 100 at a time: pass the last id seen as {@code before} for the next page.
	 * {@code ip} follows one visitor; {@code path} matches part of the path, ignoring case.
	 */
	@GetMapping("/requests")
	public List<RequestView> requests(@RequestParam(required = false) @Nullable Long before,
			@RequestParam(required = false) @Nullable String ip,
			@RequestParam(required = false) @Nullable String path) {
		recorder.flush();
		return accessLog.search(before == null ? Long.MAX_VALUE : before, stripped(ip), stripped(path),
				Limit.of(PAGE)).stream().map(RequestView::of).toList();
	}

	/** Visits of more than one request in the last {@code days} days (1 to 90), most recently active first. */
	@GetMapping("/journeys")
	public List<Journey> journeys(@RequestParam(defaultValue = "7") int days) {
		recorder.flush();
		OffsetDateTime since = OffsetDateTime.now(clock).minusDays(Math.clamp(days, 1, MAX_DAYS));
		return accessLog.journeys(since, Limit.of(JOURNEYS));
	}

	/** Every request one visit made, oldest first (its latest {@value #JOURNEY_STEPS} if it made more). */
	@GetMapping("/journeys/{visit}")
	public List<RequestView> journey(@PathVariable String visit) {
		recorder.flush();
		return accessLog.findByVisitIdOrderByIdDesc(visit.strip(), Limit.of(JOURNEY_STEPS)).stream()
				.map(RequestView::of).toList().reversed();
	}

	private static String stripped(@Nullable String value) {
		return value == null ? "" : value.strip();
	}

	public record Summary(int days, long requests, long visitors, List<Visitor> topVisitors, List<Count> topPaths,
			List<Count> topReferers, List<Count> topCountries) {
	}

	/** One client IP's activity. The username is set if anyone signed in from it. */
	public record Visitor(String ip, @Nullable String country, Long requests, OffsetDateTime firstSeen,
			OffsetDateTime lastSeen, @Nullable String username, @Nullable String userAgent) {
	}

	public record Count(String key, Long count) {
	}

	/** One visit: a browser session, from its first request until 30 minutes after its last. */
	public record Journey(String visit, @Nullable String ip, @Nullable String country, Long requests, Long pages,
			OffsetDateTime start, OffsetDateTime end, @Nullable String username, @Nullable String userAgent) {
	}

	public record RequestView(long id, OffsetDateTime at, String requestId, String method, String path, int status,
			int durationMs, String ip, @Nullable String country, @Nullable String referer,
			@Nullable String userAgent, @Nullable String username, @Nullable String visit) {

		static RequestView of(AccessLogEntry e) {
			return new RequestView(e.getId(), e.getAt(), e.getRequestId(), e.getMethod(), e.getPath(), e.getStatus(),
					e.getDurationMs(), e.getClientIp(), e.getCountry(), e.getReferer(), e.getUserAgent(),
					e.getUsername(), e.getVisitId());
		}
	}
}
