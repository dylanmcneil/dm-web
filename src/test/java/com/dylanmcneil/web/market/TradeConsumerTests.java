package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Quote;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class TradeConsumerTests {

	private final JsonMapper json = JsonMapper.builder().build();
	private final MarketBook book = new MarketBook(MarketBookTests.props(120, 25));
	private final MarketStream stream = mock(MarketStream.class);
	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final TradeConsumer consumer = new TradeConsumer(json, book, stream, null, meters,
			Clock.fixed(Instant.parse("2026-11-27T12:00:00Z"), ZoneOffset.UTC));

	private double consumed(String outcome) {
		return meters.get("site.market.trades.consumed").tag("outcome", outcome).counter().count();
	}

	@Test
	void appliesTradesAndStreamsThem() {
		Trade trade = MarketBookTests.trade("GRNW", "28.00", 300);
		consumer.onTrade(json.writeValueAsString(trade));

		assertThat(book.quote("GRNW").last()).isEqualByComparingTo("28.00");
		verify(stream).publish(eq(trade), argThat((Quote q) -> q.volume() == 300 && q.history().isEmpty()));
		assertThat(consumed("applied")).isEqualTo(1);
		assertThat(meters.get("site.market.last_trade.age").gauge().value()).isZero();
	}

	@Test
	void skipsUnreadableMessagesAndUnknownSymbols() {
		consumer.onTrade("not json");
		consumer.onTrade(json.writeValueAsString(MarketBookTests.trade("NOPE", "1.00", 10)));

		assertThat(book.snapshot().trades()).isEmpty();
		verify(stream, never()).publish(any(), any());
		assertThat(consumed("unreadable")).isEqualTo(1);
		assertThat(consumed("unknown_symbol")).isEqualTo(1);
		assertThat(meters.get("site.market.last_trade.age").gauge().value()).isNaN();
	}

	@Test
	void streamDropsClosedSubscribers() {
		MarketStream real = new MarketStream(meters);
		real.subscribe("a").complete();
		real.subscribe("a");
		real.publish(MarketBookTests.trade("GRNW", "28.00", 10), book.quote("GRNW"));
		assertThat(real.subscribers()).isEqualTo(1);
		assertThat(meters.get("site.market.stream.subscribers").gauge().value()).isEqualTo(1);
		real.closeAll();
		assertThat(real.subscribers()).isZero();
	}
}
