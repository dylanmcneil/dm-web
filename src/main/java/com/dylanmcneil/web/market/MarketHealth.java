package com.dylanmcneil.web.market;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * The {@code market} health component: DOWN once no trade has been applied for {@link #STALE_AFTER}, so a stalled
 * market (broker, simulator or consumer stuck) shows up in the uptime check ({@code /actuator/health/uptime}) instead
 * of only on the admin Metrics tab. UNKNOWN before the first trade, which does not pull the overall status down.
 * Reads memory only, never the database.
 */
@Component("market")
@ConditionalOnBooleanProperty("market.enabled")
public class MarketHealth implements HealthIndicator {

	/** A trade is simulated every 250 ms, so a minute without one means something is stuck. */
	static final Duration STALE_AFTER = Duration.ofMinutes(1);

	private final TradeConsumer consumer;
	private final Clock clock;

	@Autowired
	public MarketHealth(TradeConsumer consumer) {
		this(consumer, Clock.systemUTC());
	}

	MarketHealth(TradeConsumer consumer, Clock clock) {
		this.consumer = consumer;
		this.clock = clock;
	}

	@Override
	public Health health() {
		long last = consumer.lastAppliedMillis();
		if (last == 0) {
			return Health.unknown().withDetail("reason", "no trade yet").build();
		}
		long age = Duration.ofMillis(clock.millis() - last).toSeconds();
		Health.Builder health = age < STALE_AFTER.toSeconds() ? Health.up() : Health.down();
		return health.withDetail("lastTradeSecondsAgo", age).build();
	}
}
