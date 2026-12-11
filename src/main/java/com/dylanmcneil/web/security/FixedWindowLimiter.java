package com.dylanmcneil.web.security;

import com.dylanmcneil.web.security.LimiterStore.Count;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Counts events per client in a fixed window: once a client has {@code max} events within {@code window} of its
 * first one, {@link #retryAfter} reports how long it must wait. Counts live in a {@link LimiterStore}: the database in
 * the app, so they survive a restart, or memory. Reads and writes are serialized per limiter, which is enough for the
 * single instance the site runs as.
 */
public class FixedWindowLimiter {

	private final String bucket;
	private final int max;
	private final Duration window;
	private final Clock clock;
	private final LimiterStore store;

	public FixedWindowLimiter(String bucket, int max, Duration window, Clock clock, LimiterStore store) {
		this.bucket = bucket;
		this.max = max;
		this.window = window;
		this.clock = clock;
		this.store = store;
	}

	/** In memory, for tests and callers that need no persistence. */
	public FixedWindowLimiter(int max, Duration window, Clock clock) {
		this("memory", max, window, clock, LimiterStore.inMemory());
	}

	/** How long the client must still wait, or {@link Duration#ZERO} if it may go ahead now. */
	public synchronized Duration retryAfter(String client) {
		Count c = store.get(bucket, client);
		if (c == null || c.events() < max) {
			return Duration.ZERO;
		}
		Duration left = Duration.between(clock.instant(), c.expiresAt());
		return left.isNegative() || left.isZero() ? Duration.ZERO : left;
	}

	public synchronized void record(String client) {
		Instant now = clock.instant();
		store.removeExpired(now);
		Count c = store.get(bucket, client);
		store.put(bucket, client, c == null
				? new Count(1, now, now.plus(window))
				: new Count(c.events() + 1, c.windowStart(), c.expiresAt()));
	}

	public synchronized void reset(String client) {
		store.remove(bucket, client);
	}
}
