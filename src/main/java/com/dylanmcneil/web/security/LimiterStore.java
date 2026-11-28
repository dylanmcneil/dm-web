package com.dylanmcneil.web.security;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * Where a {@link FixedWindowLimiter} keeps its counts: in memory ({@link #inMemory()}) or in the database
 * ({@link JdbcLimiterStore}), so that limits survive a restart. Counts are keyed by a limiter's bucket and a client.
 */
public interface LimiterStore {

	/** A client's count in its current window, which ends at {@code expiresAt}. */
	record Count(int events, Instant windowStart, Instant expiresAt) {
	}

	@Nullable Count get(String bucket, String client);

	void put(String bucket, String client, Count count);

	void remove(String bucket, String client);

	/** Drops counts whose window ended at or before {@code now}. */
	void removeExpired(Instant now);

	/** A store that lives and dies with the app. */
	static LimiterStore inMemory() {
		return new MemoryLimiterStore();
	}
}
