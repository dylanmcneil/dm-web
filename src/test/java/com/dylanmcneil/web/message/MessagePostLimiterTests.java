package com.dylanmcneil.web.message;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class MessagePostLimiterTests {

	private final MessagePostLimiter limiter = new MessagePostLimiter(
			Clock.fixed(Instant.parse("2026-11-27T12:00:00Z"), ZoneOffset.UTC));

	@Test
	void limitsOneClient() {
		for (int i = 0; i < MessagePostLimiter.MAX_POSTS; i++) {
			assertThat(limiter.retryAfter("a")).isZero();
			limiter.record("a");
		}
		assertThat(limiter.retryAfter("a")).isEqualTo(MessagePostLimiter.WINDOW);
		assertThat(limiter.retryAfter("b")).as("other clients are unaffected").isZero();
	}

	@Test
	void limitsAFloodSpreadOverManyClients() {
		for (int i = 0; i < MessagePostLimiter.MAX_TOTAL_POSTS; i++) {
			assertThat(limiter.retryAfter("client-" + i)).as("not blocked yet").isZero();
			limiter.record("client-" + i);
		}
		assertThat(limiter.retryAfter("someone-new")).isEqualTo(MessagePostLimiter.WINDOW);
	}
}
