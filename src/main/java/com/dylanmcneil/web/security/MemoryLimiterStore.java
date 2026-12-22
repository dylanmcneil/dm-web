package com.dylanmcneil.web.security;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Counts kept in memory, reset on restart. Bounded: past {@link #MAX_TRACKED} counts, expired ones are dropped. */
final class MemoryLimiterStore implements LimiterStore {

	private static final int MAX_TRACKED = 10_000;

	private final Map<String, Count> counts = new ConcurrentHashMap<>();

	@Override
	public @Nullable Count get(String bucket, String client) {
		return counts.get(key(bucket, client));
	}

	@Override
	public void put(String bucket, String client, Count count) {
		if (counts.size() >= MAX_TRACKED) {
			removeExpired(count.windowStart());
		}
		counts.put(key(bucket, client), count);
	}

	@Override
	public void remove(String bucket, String client) {
		counts.remove(key(bucket, client));
	}

	@Override
	public void removeExpired(Instant now) {
		counts.values().removeIf(c -> !now.isBefore(c.expiresAt()));
	}

	private static String key(String bucket, String client) {
		return bucket + "|" + client;
	}
}
