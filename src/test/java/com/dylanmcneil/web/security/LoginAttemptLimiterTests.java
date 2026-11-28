package com.dylanmcneil.web.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptLimiterTests {

	/** A clock the test can move forward. */
	static final class MutableClock extends Clock {
		private Instant now = Instant.parse("2026-11-25T12:00:00Z");

		void advance(Duration d) {
			now = now.plus(d);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}

	private final MutableClock clock = new MutableClock();
	private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);

	private void fail(String client, int times) {
		for (int i = 0; i < times; i++) {
			limiter.recordFailure(client);
		}
	}

	@Test
	void allowsUpToTheLimitThenBlocks() {
		fail("a", LoginAttemptLimiter.MAX_FAILURES - 1);
		assertThat(limiter.retryAfter("a")).isZero();

		fail("a", 1);
		assertThat(limiter.retryAfter("a")).isEqualTo(LoginAttemptLimiter.WINDOW);
		assertThat(limiter.retryAfter("b")).as("other clients are unaffected").isZero();
	}

	@Test
	void unblocksWhenTheWindowHasPassed() {
		fail("a", LoginAttemptLimiter.MAX_FAILURES);
		clock.advance(LoginAttemptLimiter.WINDOW.minusMinutes(1));
		assertThat(limiter.retryAfter("a")).isEqualTo(Duration.ofMinutes(1));

		clock.advance(Duration.ofMinutes(1));
		assertThat(limiter.retryAfter("a")).isZero();

		// A failure after the window starts a fresh count
		fail("a", 1);
		assertThat(limiter.retryAfter("a")).isZero();
	}

	@Test
	void successClearsTheCount() {
		fail("a", LoginAttemptLimiter.MAX_FAILURES - 1);
		limiter.recordSuccess("a");
		fail("a", LoginAttemptLimiter.MAX_FAILURES - 1);
		assertThat(limiter.retryAfter("a")).isZero();
	}

	@Test
	void failuresFromManyClientsBlockEveryoneForTheWindow() {
		// Each client stays under its own limit, as an attacker rotating (or spoofing) addresses would
		int perClient = LoginAttemptLimiter.MAX_FAILURES - 1;
		for (int i = 0; i * perClient < LoginAttemptLimiter.MAX_TOTAL_FAILURES; i++) {
			assertThat(limiter.retryAfter("x")).as("not blocked yet").isZero();
			fail("attacker-" + i, perClient);
		}

		assertThat(limiter.retryAfter("admin")).isPositive();
		// Success from one client does not lift the block for everyone
		limiter.recordSuccess("attacker-0");
		assertThat(limiter.retryAfter("admin")).isPositive();

		clock.advance(LoginAttemptLimiter.WINDOW);
		assertThat(limiter.retryAfter("admin")).isZero();
	}

	@Test
	void reportsTheLongerOfTheTwoWaits() {
		for (int i = 0; i < LoginAttemptLimiter.MAX_TOTAL_FAILURES; i++) {
			limiter.recordFailure("b-" + i);
		}
		clock.advance(Duration.ofMinutes(5));
		fail("a", LoginAttemptLimiter.MAX_FAILURES);

		// The all-client block started first and has 10 minutes left; "a"'s own block has the full window
		assertThat(limiter.retryAfter("a")).isEqualTo(LoginAttemptLimiter.WINDOW);
		assertThat(limiter.retryAfter("c")).isEqualTo(LoginAttemptLimiter.WINDOW.minusMinutes(5));
	}

	@Test
	void dropsExpiredClientsWhenTrackingTooMany() {
		for (int i = 0; i < 10_000; i++) {
			limiter.recordFailure("client-" + i);
		}
		fail("blocked", LoginAttemptLimiter.MAX_FAILURES);
		clock.advance(LoginAttemptLimiter.WINDOW);
		limiter.recordFailure("newcomer");
		assertThat(limiter.retryAfter("blocked")).isZero();
		assertThat(limiter.retryAfter("newcomer")).isZero();
	}
}
