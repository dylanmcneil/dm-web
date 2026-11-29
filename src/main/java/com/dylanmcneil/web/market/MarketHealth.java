package com.dylanmcneil.web.market;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * The {@code market} health component: {@link #STALLED} once no trade has been applied for {@link #STALE_AFTER}, so a
 * stuck broker, simulator or consumer shows up in the uptime check ({@code /actuator/health/uptime}) instead of only
 * on the admin Metrics tab. UNKNOWN before the first trade, until {@link #STARTUP_GRACE} is over.
 * <p>
 * STALLED rather than DOWN because Render restarts the app when {@code /actuator/health} fails, and the rest of the
 * site works without the market. That endpoint ignores a status it does not list; only the uptime group lists this one
 * (application.properties). Reads memory only, never the database.
 */
@Component("market")
@ConditionalOnBooleanProperty("market.enabled")
public class MarketHealth implements HealthIndicator {

	/** A trade is simulated every 250 ms, so a minute without one means something is stuck. */
	static final Duration STALE_AFTER = Duration.ofMinutes(1);

	/** How long the first trade may take after a start, which is slow on Render's free plan. */
	static final Duration STARTUP_GRACE = Duration.ofMinutes(5);

	static final Status STALLED = new Status("STALLED");

	private final TradeConsumer consumer;
	private final Clock clock;
	private final long startedAt;

	@Autowired
	public MarketHealth(TradeConsumer consumer) {
		this(consumer, Clock.systemUTC());
	}

	MarketHealth(TradeConsumer consumer, Clock clock) {
		this.consumer = consumer;
		this.clock = clock;
		this.startedAt = clock.millis();
	}

	@Override
	public Health health() {
		long last = consumer.lastAppliedMillis();
		if (last == 0) {
			boolean starting = clock.millis() - startedAt < STARTUP_GRACE.toMillis();
			return Health.status(starting ? Status.UNKNOWN : STALLED).withDetail("reason", "no trade yet").build();
		}
		long age = Duration.ofMillis(clock.millis() - last).toSeconds();
		Health.Builder health = age < STALE_AFTER.toSeconds() ? Health.up() : Health.status(STALLED);
		return health.withDetail("lastTradeSecondsAgo", age).build();
	}
}
