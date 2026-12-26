package com.dylanmcneil.web.market;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MarketHealthTests {

	static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

	final JsonMapper json = JsonMapper.builder().build();
	final TradeConsumer consumer = new TradeConsumer(json, new MarketBook(MarketBookTests.props(3, 2)),
			mock(MarketStream.class), null, new SimpleMeterRegistry(), Clock.fixed(NOW, ZoneOffset.UTC));

	MarketHealth healthAt(Instant now) {
		return new MarketHealth(consumer, Clock.fixed(now, ZoneOffset.UTC));
	}

	@Test
	void unknownBeforeTheFirstTrade() {
		assertThat(healthAt(NOW).health().getStatus()).isEqualTo(Status.UNKNOWN);
	}

	@Test
	void stalledIfTheFirstTradeNeverComes() {
		Clock clock = mock(Clock.class);
		when(clock.millis()).thenReturn(NOW.toEpochMilli());
		MarketHealth market = new MarketHealth(consumer, clock);
		when(clock.millis()).thenReturn(NOW.plus(MarketHealth.STARTUP_GRACE).toEpochMilli());
		assertThat(market.health().getStatus()).isEqualTo(MarketHealth.STALLED);
	}

	@Test
	void upWhileTradesKeepComing() {
		consumer.onTrade(json.writeValueAsString(MarketBookTests.trade("NOVA", "185.00", 10)));
		var health = healthAt(NOW.plusSeconds(30)).health();
		assertThat(health.getStatus()).isEqualTo(Status.UP);
		assertThat(health.getDetails()).containsEntry("lastTradeSecondsAgo", 30L);
	}

	@Test
	void stalledOnceTradesStop() {
		consumer.onTrade(json.writeValueAsString(MarketBookTests.trade("NOVA", "185.00", 10)));
		assertThat(healthAt(NOW.plus(MarketHealth.STALE_AFTER)).health().getStatus()).isEqualTo(MarketHealth.STALLED);
	}
}
