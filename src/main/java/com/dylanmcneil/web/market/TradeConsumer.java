package com.dylanmcneil.web.market;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reads every trade off the topic into the {@link MarketBook} and on to the browsers watching.
 *
 * <p>Each instance gets its own consumer group and starts from the earliest retained trade, so every instance sees
 * every trade and a restarted one rebuilds today's market by replaying the log. Each new trade is also saved by the
 * {@link TradeStore}, if there is one; trades the book already restored from it are skipped.
 *
 * <p>Metrics: {@code site.market.trades.consumed}, tagged {@code outcome} applied, restored (already in the book from
 * the database), unreadable or unknown_symbol, and {@code site.market.last_trade.age}, the seconds since a trade was
 * last applied (a market that has stopped moving shows up there first).
 */
@Component
@ConditionalOnBooleanProperty("market.enabled")
public class TradeConsumer {

	private static final Logger LOG = LoggerFactory.getLogger(TradeConsumer.class);

	private final JsonMapper json;
	private final MarketBook book;
	private final MarketStream stream;
	private final @Nullable TradeStore store;
	private final Clock clock;
	private final Counter applied;
	private final Counter restored;
	private final Counter unreadable;
	private final Counter unknownSymbol;
	/** When a trade was last applied, in epoch millis; 0 until the first one. */
	private final AtomicLong lastApplied = new AtomicLong();

	@Autowired
	public TradeConsumer(JsonMapper json, MarketBook book, MarketStream stream, ObjectProvider<TradeStore> store,
			MeterRegistry meters) {
		this(json, book, stream, store.getIfAvailable(), meters, Clock.systemUTC());
	}

	TradeConsumer(JsonMapper json, MarketBook book, MarketStream stream, @Nullable TradeStore store,
			MeterRegistry meters, Clock clock) {
		this.json = json;
		this.book = book;
		this.stream = stream;
		this.store = store;
		this.clock = clock;
		this.applied = counter(meters, "applied");
		this.restored = counter(meters, "restored");
		this.unreadable = counter(meters, "unreadable");
		this.unknownSymbol = counter(meters, "unknown_symbol");
		Gauge.builder("site.market.last_trade.age", lastApplied, last -> secondsSince(last.get(), clock))
				.description("Seconds since a trade was last applied to the market (NaN before the first)")
				.baseUnit("seconds")
				.register(meters);
	}

	private static Counter counter(MeterRegistry meters, String outcome) {
		return Counter.builder("site.market.trades.consumed").description("Trades read off Kafka")
				.tag("outcome", outcome).register(meters);
	}

	@KafkaListener(id = "market-view", topics = "${market.topic:market.trades}",
			groupId = "#{'market-view-' + T(java.util.UUID).randomUUID()}",
			properties = "auto.offset.reset=earliest")
	public void onTrade(String message) {
		Trade trade;
		try {
			trade = json.readValue(message, Trade.class);
		} catch (JacksonException e) {
			unreadable.increment();
			LOG.warn("Skipping unreadable trade message: {}", e.getOriginalMessage());
			return;
		}
		if (!book.isNew(trade)) {
			restored.increment();
			return;
		}
		var quote = book.apply(trade);
		if (quote.isEmpty()) {
			unknownSymbol.increment();
			LOG.warn("Skipping trade for unknown symbol {}", trade.symbol());
			return;
		}
		applied.increment();
		lastApplied.set(clock.millis());
		stream.publish(trade, quote.get().withoutHistory());
		if (store != null) {
			store.save(trade);
		}
	}

	/** When a trade was last applied, in epoch millis; 0 until the first one. */
	long lastAppliedMillis() {
		return lastApplied.get();
	}

	private static double secondsSince(long epochMillis, Clock clock) {
		return epochMillis == 0 ? Double.NaN : (clock.millis() - epochMillis) / 1000.0;
	}
}
