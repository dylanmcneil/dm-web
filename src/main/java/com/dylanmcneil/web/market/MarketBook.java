package com.dylanmcneil.web.market;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The market as built from the trades topic: a quote per listing and the latest trades. It holds no state of its
 * own making; every change comes from a {@link Trade} that {@link TradeConsumer} read from Kafka.
 */
@Component
@ConditionalOnBooleanProperty("market.enabled")
public class MarketBook {

	/** One listing's prices since the market opened, plus its recent prices (oldest first) for charting. */
	public record Quote(String symbol, String name, String sector, BigDecimal open, BigDecimal last,
			BigDecimal high, BigDecimal low, BigDecimal change, BigDecimal changePercent, long volume, long trades,
			List<BigDecimal> history) {

		/** The same quote without its history: what each streamed trade carries. */
		public Quote withoutHistory() {
			return new Quote(symbol, name, sector, open, last, high, low, change, changePercent, volume, trades,
					List.of());
		}
	}

	/** Everything a page needs to draw the market before the stream starts: quotes and newest trades first. */
	public record Snapshot(List<Quote> quotes, List<Trade> trades) {
	}

	/** A listing as {@link TradeStore} saved it: totals over its stored trades, and its latest prices oldest first. */
	public record Saved(String symbol, long trades, long volume, BigDecimal high, BigDecimal low,
			List<BigDecimal> prices) {
	}

	private static final class Book {
		final Listing listing;
		BigDecimal last;
		BigDecimal high;
		BigDecimal low;
		long volume;
		long trades;
		final Deque<BigDecimal> history = new ArrayDeque<>();

		Book(Listing listing) {
			this.listing = listing;
			this.last = listing.openPrice();
			this.high = last;
			this.low = last;
			history.add(last);
		}

		Quote quote() {
			BigDecimal open = listing.openPrice();
			BigDecimal change = last.subtract(open);
			BigDecimal percent = change.multiply(BigDecimal.valueOf(100)).divide(open, 2, RoundingMode.HALF_UP);
			return new Quote(listing.symbol(), listing.name(), listing.sector(), open, last, high, low, change,
					percent, volume, trades, List.copyOf(history));
		}
	}

	private final int historySize;
	private final int recentTrades;
	private final Map<String, Book> books = new LinkedHashMap<>();
	private final Deque<Trade> recent = new ArrayDeque<>();
	/** Time of the newest restored trade; trades up to it are already in the book. */
	private Instant restoredUntil;

	public MarketBook(MarketProperties props) {
		this.historySize = props.historySize();
		this.recentTrades = props.recentTrades();
		Listing.ALL.forEach(l -> books.put(l.symbol(), new Book(l)));
	}

	/**
	 * Puts back the market saved by {@link TradeStore}, before any trade is read off Kafka.
	 *
	 * @param recentTrades the newest saved trades, newest first
	 */
	public synchronized void restore(List<Saved> listings, List<Trade> recentTrades) {
		for (Saved saved : listings) {
			Book book = books.get(saved.symbol());
			if (book == null || saved.prices().isEmpty()) {
				continue;
			}
			book.last = saved.prices().getLast();
			book.high = book.high.max(saved.high());
			book.low = book.low.min(saved.low());
			book.volume = saved.volume();
			book.trades = saved.trades();
			book.history.addAll(saved.prices());
			while (book.history.size() > historySize) {
				book.history.removeFirst();
			}
		}
		recentTrades.stream().limit(this.recentTrades).forEach(recent::addLast);
		recentTrades.stream().map(Trade::time).max(Comparator.naturalOrder()).ifPresent(t -> restoredUntil = t);
	}

	/** False for a trade the book already has from {@link #restore}, as when Kafka replays its log. */
	public synchronized boolean isNew(Trade trade) {
		return restoredUntil == null || trade.time().isAfter(restoredUntil);
	}

	/** Applies a trade and returns the listing's new quote, or empty for a symbol not on this exchange. */
	public synchronized Optional<Quote> apply(Trade trade) {
		Book book = books.get(trade.symbol());
		if (book == null) {
			return Optional.empty();
		}
		book.last = trade.price();
		book.high = book.high.max(trade.price());
		book.low = book.low.min(trade.price());
		book.volume += trade.quantity();
		book.trades++;
		book.history.addLast(trade.price());
		while (book.history.size() > historySize) {
			book.history.removeFirst();
		}
		recent.addFirst(trade);
		while (recent.size() > recentTrades) {
			recent.removeLast();
		}
		return Optional.of(book.quote());
	}

	public synchronized Snapshot snapshot() {
		List<Quote> quotes = new ArrayList<>();
		books.values().forEach(b -> quotes.add(b.quote()));
		return new Snapshot(quotes, List.copyOf(recent));
	}

	public synchronized Quote quote(String symbol) {
		Book book = books.get(symbol);
		if (book == null) {
			throw new IllegalArgumentException("Unknown symbol " + symbol);
		}
		return book.quote();
	}
}
