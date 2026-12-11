package com.dylanmcneil.web.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Slows password guessing: after {@link #MAX_FAILURES} failed logins from one client within {@link #WINDOW},
 * further attempts from it are refused until the window has passed. A successful login clears that client's count.
 * <p>
 * There is a single admin account, so failures are also counted across all clients: after
 * {@link #MAX_TOTAL_FAILURES} in a window, every login is refused until it ends. That bounds guessing from many
 * addresses (or spoofed ones) at the cost of letting a determined attacker keep the admin out for a while.
 * <p>
 * The counts are kept in the database ({@link JdbcLimiterStore}), so restarting the app does not reset them.
 * <p>
 * Every attempt is counted in the {@code site.logins} metric, tagged {@code outcome} success, failure or throttled.
 */
@Component
public class LoginAttemptLimiter {

	static final int MAX_FAILURES = 5;
	static final int MAX_TOTAL_FAILURES = 30;
	static final Duration WINDOW = Duration.ofMinutes(15);
	static final String METRIC = "site.logins";

	/** The key all failures are also counted under. Not a valid IP address, so no client can share it. */
	private static final String EVERYONE = "*";

	private final FixedWindowLimiter failures;
	private final FixedWindowLimiter allFailures;
	private final Counter succeeded;
	private final Counter failed;
	private final Counter throttled;

	@Autowired
	public LoginAttemptLimiter(MeterRegistry meters, LimiterStore store) {
		this(Clock.systemUTC(), meters, store);
	}

	LoginAttemptLimiter(Clock clock) {
		this(clock, new SimpleMeterRegistry(), LimiterStore.inMemory());
	}

	LoginAttemptLimiter(Clock clock, MeterRegistry meters, LimiterStore store) {
		this.failures = new FixedWindowLimiter("login", MAX_FAILURES, WINDOW, clock, store);
		this.allFailures = new FixedWindowLimiter("login-all", MAX_TOTAL_FAILURES, WINDOW, clock, store);
		this.succeeded = counter(meters, "success");
		this.failed = counter(meters, "failure");
		this.throttled = counter(meters, "throttled");
	}

	private static Counter counter(MeterRegistry meters, String outcome) {
		return Counter.builder(METRIC).description("Admin login attempts").tag("outcome", outcome).register(meters);
	}

	/** How long the client must still wait, or {@link Duration#ZERO} if it may try now. */
	public Duration retryAfter(String client) {
		Duration own = failures.retryAfter(client);
		Duration everyone = allFailures.retryAfter(EVERYONE);
		return own.compareTo(everyone) >= 0 ? own : everyone;
	}

	public void recordFailure(String client) {
		failed.increment();
		failures.record(client);
		allFailures.record(EVERYONE);
	}

	public void recordSuccess(String client) {
		succeeded.increment();
		failures.reset(client);
	}

	/** An attempt refused by {@link LoginThrottleFilter} before the password was checked. */
	void recordThrottled() {
		throttled.increment();
	}
}
