package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Quote;
import com.dylanmcneil.web.market.Trade.Side;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Saving trades to the Flyway-migrated database (H2, or Postgres with -PtestDb=postgres) and rebuilding a book. */
@SpringBootTest
class TradeStoreTests {

	static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

	@Autowired
	DataSource dataSource;

	JdbcClient jdbc;

	@BeforeEach
	void setUp() {
		jdbc = JdbcClient.create(dataSource);
		jdbc.sql("delete from market_trade").update();
	}

	TradeStore store(MarketBook book) {
		return new TradeStore(jdbc, book, MarketBookTests.props(3, 2), Clock.fixed(NOW, ZoneOffset.UTC));
	}

	static Trade trade(String id, String symbol, String price, int quantity, int secondsAgo) {
		return new Trade(id, symbol, Side.SELL, quantity, new BigDecimal(price), "Cobalt Quant",
				NOW.minusSeconds(secondsAgo));
	}

	@Test
	void savesEachTradeOnce() {
		TradeStore store = store(new MarketBook(MarketBookTests.props(3, 2)));
		Trade trade = trade("a", "NOVA", "185.00", 10, 5);
		store.save(trade);
		store.save(trade);
		store.flush();
		store.save(trade);
		store.flush();
		assertThat(jdbc.sql("select count(*) from market_trade").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void writesNothingUntilFlushed() {
		TradeStore store = store(new MarketBook(MarketBookTests.props(3, 2)));
		store.flush();
		store.save(trade("a", "NOVA", "185.00", 10, 5));
		assertThat(jdbc.sql("select count(*) from market_trade").query(Long.class).single()).isZero();
		store.flush();
		assertThat(jdbc.sql("select count(*) from market_trade").query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void dropsTradesOnceTheQueueIsFull() {
		TradeStore store = store(new MarketBook(MarketBookTests.props(3, 2)));
		for (int i = 0; i <= TradeStore.QUEUE_CAPACITY; i++) {
			store.save(trade("q" + i, "NOVA", "185.00", 10, 5));
		}
		store.flush();
		assertThat(jdbc.sql("select count(*) from market_trade").query(Long.class).single())
				.isEqualTo(TradeStore.QUEUE_CAPACITY);
	}

	@Test
	void restoresTheMarketFromSavedTrades() {
		TradeStore writer = store(new MarketBook(MarketBookTests.props(3, 2)));
		writer.save(trade("1", "NOVA", "190.00", 100, 40));
		writer.save(trade("2", "NOVA", "170.00", 50, 30));
		writer.save(trade("3", "NOVA", "186.00", 20, 20));
		writer.save(trade("4", "NOVA", "187.00", 30, 10));
		writer.save(trade("5", "QBIT", "63.00", 10, 5));
		writer.flush();

		MarketBook book = new MarketBook(MarketBookTests.props(3, 2));
		store(book).restore();

		Quote nova = book.quote("NOVA");
		assertThat(nova.last()).isEqualByComparingTo("187.00");
		assertThat(nova.high()).isEqualByComparingTo("190.00");
		assertThat(nova.low()).isEqualByComparingTo("170.00");
		assertThat(nova.volume()).isEqualTo(200);
		assertThat(nova.trades()).isEqualTo(4);
		assertThat(nova.history()).extracting(BigDecimal::toPlainString)
				.containsExactly("170.00", "186.00", "187.00");
		assertThat(book.quote("QBIT").last()).isEqualByComparingTo("63.00");
		assertThat(book.quote("ORCH").trades()).isZero();
		assertThat(book.snapshot().trades()).extracting(Trade::id).containsExactly("5", "4");

		// Replayed trades are already in; later ones are not
		assertThat(book.isNew(trade("4", "NOVA", "187.00", 30, 10))).isFalse();
		assertThat(book.isNew(trade("6", "NOVA", "188.00", 10, 0))).isTrue();
	}

	@Test
	void nothingSavedLeavesTheMarketAtItsOpen() {
		MarketBook book = new MarketBook(MarketBookTests.props(3, 2));
		store(book).restore();
		assertThat(book.quote("NOVA").last()).isEqualByComparingTo("184.20");
		assertThat(book.isNew(trade("x", "NOVA", "1.00", 10, 100_000))).isTrue();
	}

	@Test
	void prunesTradesOlderThanTheirKeep() {
		TradeStore store = store(new MarketBook(MarketBookTests.props(3, 2)));
		store.save(trade("old", "NOVA", "185.00", 10, 2 * 24 * 3600));
		store.save(trade("new", "NOVA", "185.00", 10, 60));
		store.flush();
		store.prune();
		assertThat(jdbc.sql("select id from market_trade").query(String.class).list()).containsExactly("new");
	}

	@Test
	void consumerSavesTradesItApplies() {
		MarketBook book = new MarketBook(MarketBookTests.props(3, 2));
		TradeStore store = store(book);
		var json = tools.jackson.databind.json.JsonMapper.builder().build();
		TradeConsumer consumer = new TradeConsumer(json, book, mock(MarketStream.class), store,
				new io.micrometer.core.instrument.simple.SimpleMeterRegistry(), java.time.Clock.systemUTC());

		consumer.onTrade(json.writeValueAsString(trade("c", "HRBR", "41.50", 10, 1)));
		consumer.onTrade(json.writeValueAsString(trade("u", "NOPE", "1.00", 10, 1)));
		assertThat(jdbc.sql("select count(*) from market_trade").query(Long.class).single())
				.as("queued, not yet written").isZero();
		store.flush();

		assertThat(jdbc.sql("select id from market_trade").query(String.class).list()).containsExactly("c");
	}
}
