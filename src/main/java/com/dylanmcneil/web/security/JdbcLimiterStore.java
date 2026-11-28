package com.dylanmcneil.web.security;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Counts kept in the {@code rate_limit} table, so a restart or redeploy does not reset the login and guestbook
 * limits. Only touched when someone logs in or posts, never on a schedule, so it never wakes the database by itself.
 * Expired rows are deleted as new counts are written.
 */
@Component
public class JdbcLimiterStore implements LimiterStore {

	private final JdbcClient jdbc;

	public JdbcLimiterStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public @Nullable Count get(String bucket, String client) {
		return jdbc.sql("select events, window_start, expires_at from rate_limit where bucket = ? and client = ?")
				.params(bucket, client)
				.query((rs, i) -> new Count(rs.getInt("events"),
						rs.getObject("window_start", OffsetDateTime.class).toInstant(),
						rs.getObject("expires_at", OffsetDateTime.class).toInstant()))
				.optional()
				.orElse(null);
	}

	@Override
	public void put(String bucket, String client, Count count) {
		int updated = jdbc.sql("""
				update rate_limit set events = ?, window_start = ?, expires_at = ?
				where bucket = ? and client = ?""")
				.params(count.events(), utc(count.windowStart()), utc(count.expiresAt()), bucket, client)
				.update();
		if (updated == 0) {
			jdbc.sql("""
					insert into rate_limit (bucket, client, events, window_start, expires_at)
					values (?, ?, ?, ?, ?)""")
					.params(bucket, client, count.events(), utc(count.windowStart()), utc(count.expiresAt()))
					.update();
		}
	}

	@Override
	public void remove(String bucket, String client) {
		jdbc.sql("delete from rate_limit where bucket = ? and client = ?").params(bucket, client).update();
	}

	@Override
	public void removeExpired(Instant now) {
		jdbc.sql("delete from rate_limit where expires_at <= ?").param(utc(now)).update();
	}

	private static OffsetDateTime utc(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}
}
