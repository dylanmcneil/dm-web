package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.Trade.Side;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TradeSimulatorTests {

	private static final Instant NOW = Instant.parse("2026-11-26T12:00:00Z");

	private final JsonMapper json = JsonMapper.builder().build();
	private final MarketBook book = new MarketBook(MarketBookTests.props(120, 25));
	private final MeterRegistry meters = new SimpleMeterRegistry();

	@SuppressWarnings("unchecked")
	private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);

	private TradeSimulator simulator(long seed) {
		return new TradeSimulator(kafka, json, book, MarketBookTests.props(120, 25), new SplittableRandom(seed),
				Clock.fixed(NOW, ZoneOffset.UTC), meters);
	}

	@Test
	void tradesAreValidAndVaried() {
		TradeSimulator simulator = simulator(42);
		List<Trade> trades = new ArrayList<>();
		for (int i = 0; i < 2_000; i++) {
			Trade trade = simulator.nextTrade();
			trades.add(trade);
			book.apply(trade);
		}

		assertThat(trades).allSatisfy(t -> {
			assertThat(Listing.of(t.symbol())).isNotNull();
			assertThat(t.quantity()).isPositive().matches(q -> q % 10 == 0);
			assertThat(t.price()).isPositive();
			assertThat(t.price().scale()).isEqualTo(2);
			assertThat(TradeSimulator.TRADERS).contains(t.trader());
			assertThat(t.time()).isEqualTo(NOW);
		});
		assertThat(trades).extracting(Trade::side).contains(Side.BUY, Side.SELL);
		assertThat(trades).extracting(Trade::symbol).containsAll(Listing.ALL.stream().map(Listing::symbol).toList());
		assertThat(trades).extracting(Trade::id).doesNotHaveDuplicates();
	}

	/** Prices must neither freeze nor run away over a long session. */
	@Test
	void pricesMoveButStayNearTheOpen() {
		TradeSimulator simulator = simulator(7);
		for (int i = 0; i < 20_000; i++) {
			book.apply(simulator.nextTrade());
		}
		for (Listing listing : Listing.ALL) {
			BigDecimal last = book.quote(listing.symbol()).last();
			double ratio = last.doubleValue() / listing.openPrice().doubleValue();
			assertThat(last).as(listing.symbol()).isNotEqualByComparingTo(listing.openPrice());
			assertThat(ratio).as(listing.symbol()).isBetween(0.6, 1.6);
		}
	}

	@Test
	void publishesTradesToKafkaKeyedBySymbol() {
		when(kafka.send(eq("market.trades"), anyString(), anyString()))
				.thenReturn(CompletableFuture.<SendResult<String, String>>failedFuture(
						new IllegalStateException("broker down")));
		simulator(1).placeTrade();

		ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
		ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
		verify(kafka).send(eq("market.trades"), key.capture(), value.capture());
		Trade sent = json.readValue(value.getValue(), Trade.class);
		assertThat(sent.symbol()).isEqualTo(key.getValue());
		assertThat(sent.time()).isEqualTo(NOW);
		assertThat(meters.get("site.market.trades.published").tag("result", "failed").counter().count()).isEqualTo(1);
	}

	@Test
	@SuppressWarnings("unchecked")
	void countsTradesKafkaAccepted() {
		when(kafka.send(eq("market.trades"), anyString(), anyString()))
				.thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
		simulator(1).placeTrade();
		simulator(2).placeTrade();
		assertThat(meters.get("site.market.trades.published").tag("result", "ok").counter().count()).isEqualTo(2);
		assertThat(meters.get("site.market.trades.published").tag("result", "failed").counter().count()).isZero();
	}
}
