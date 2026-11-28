package com.dylanmcneil.web.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts events per client in a fixed window: once a client has {@code max} events within {@code window} of its
 * first one, {@link #retryAfter} reports how long it must wait. State is in memory, so it resets on restart, which
 * is fine for a single-instance deployment.
 */
public class FixedWindowLimiter {

	/** Bounds memory if many clients show up once; expired entries are dropped first. */
	private static final int MAX_TRACKED_CLIENTS = 10_000;

	private final int max;
	private final Duration window;
	private final Clock clock;
	private final Map<String, Count> counts = new ConcurrentHashMap<>();

	public FixedWindowLimiter(int max, Duration window, Clock clock) {
		this.max = max;
		this.window = window;
		this.clock = clock;
	}

	/** How long the client must still wait, or {@link Duration#ZERO} if it may go ahead now. */
	public Duration retryAfter(String client) {
		Count c = counts.get(client);
		if (c == null || c.events() < max) {
			return Duration.ZERO;
		}
		Duration left = Duration.between(clock.instant(), c.windowStart().plus(window));
		return left.isNegative() || left.isZero() ? Duration.ZERO : left;
	}

	public void record(String client) {
		Instant now = clock.instant();
		if (counts.size() >= MAX_TRACKED_CLIENTS) {
			counts.values().removeIf(c -> isExpired(c, now));
		}
		counts.compute(client, (_, c) -> c == null || isExpired(c, now)
				? new Count(1, now)
				: new Count(c.events() + 1, c.windowStart()));
	}

	public void reset(String client) {
		counts.remove(client);
	}

	private boolean isExpired(Count c, Instant now) {
		return !now.isBefore(c.windowStart().plus(window));
	}

	private record Count(int events, Instant windowStart) {
	}
}
