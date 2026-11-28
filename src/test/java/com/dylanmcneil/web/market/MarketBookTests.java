package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Quote;
import com.dylanmcneil.web.market.Trade.Side;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarketBookTests {

	static MarketProperties props(int historySize, int recentTrades) {
		return new MarketProperties(true, false, "market.trades", true, Duration.ofMillis(250), Duration.ofHours(1),
				historySize, recentTrades, true, Duration.ofDays(1));
	}

	static Trade trade(String symbol, String price, int quantity) {
		return new Trade("t-" + price, symbol, Side.BUY, quantity, new BigDecimal(price), "Aster Capital",
				Instant.parse("2026-11-26T12:00:00Z"));
	}

	@Test
	void startsEveryListingAtItsOpen() {
		MarketBook book = new MarketBook(props(5, 5));
		assertThat(book.snapshot().quotes()).hasSize(Listing.ALL.size());
		Quote nova = book.quote("NOVA");
		assertThat(nova.last()).isEqualByComparingTo("184.20");
		assertThat(nova.change()).isEqualByComparingTo("0");
		assertThat(nova.volume()).isZero();
		assertThat(nova.history()).containsExactly(new BigDecimal("184.20"));
		assertThat(book.snapshot().trades()).isEmpty();
	}

	@Test
	void tradesMoveTheQuote() {
		MarketBook book = new MarketBook(props(5, 5));
		book.apply(trade("NOVA", "190.00", 100));
		Quote nova = book.apply(trade("NOVA", "180.00", 50)).orElseThrow();

		assertThat(nova.last()).isEqualByComparingTo("180.00");
		assertThat(nova.high()).isEqualByComparingTo("190.00");
		assertThat(nova.low()).isEqualByComparingTo("180.00");
		assertThat(nova.change()).isEqualByComparingTo("-4.20");
		assertThat(nova.changePercent()).isEqualByComparingTo("-2.28");
		assertThat(nova.volume()).isEqualTo(150);
		assertThat(nova.trades()).isEqualTo(2);
		assertThat(nova.withoutHistory().history()).isEmpty();
		// Other listings are untouched
		assertThat(book.quote("QBIT").trades()).isZero();
	}

	@Test
	void keepsOnlyRecentHistoryAndTrades() {
		MarketBook book = new MarketBook(props(3, 2));
		book.apply(trade("ORCH", "36.00", 10));
		book.apply(trade("ORCH", "37.00", 10));
		book.apply(trade("ORCH", "38.00", 10));

		assertThat(book.quote("ORCH").history()).extracting(BigDecimal::toPlainString)
				.containsExactly("36.00", "37.00", "38.00");
		assertThat(book.snapshot().trades()).extracting(t -> t.price().toPlainString())
				.containsExactly("38.00", "37.00");
	}

	@Test
	void ignoresUnknownSymbols() {
		MarketBook book = new MarketBook(props(5, 5));
		assertThat(book.apply(trade("NOPE", "1.00", 10))).isEmpty();
		assertThat(book.snapshot().trades()).isEmpty();
		assertThatThrownBy(() -> book.quote("NOPE")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Listing.of("NOPE")).isInstanceOf(IllegalArgumentException.class);
		assertThat(Listing.of("SKYW").name()).isEqualTo("Skyward Aero");
	}
}
