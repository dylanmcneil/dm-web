package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Quote;
import com.dylanmcneil.web.market.Trade.Side;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * A crowd of made-up traders. Each tick one of them looks at a listing's price <em>as the {@link MarketBook} last
 * saw it on Kafka</em>, decides to buy or sell, and publishes the resulting trade to the trades topic. The trade
 * moves the price only once it comes back off the topic, so Kafka is the single source of truth.
 *
 * <p>Price model: a random walk (each listing has its own volatility), nudged up by buys and down by sells in
 * proportion to size. Traders lean slightly towards the recent trend, and away from big moves since the open,
 * which keeps prices from wandering off.
 *
 * <p>Each send is counted in {@code site.market.trades.published}, tagged {@code result} ok or failed.
 */
@Component
@ConditionalOnBooleanProperty({"market.enabled", "market.simulate"})
public class TradeSimulator {

	static final List<String> TRADERS = List.of("Aster Capital", "Bluefin Partners", "Cobalt Quant", "Driftwood Fund",
			"Ember Securities", "Fjord Asset Mgmt", "Granite Hill", "Helix Trading", "Ironbark Pension",
			"Juniper Retail", "Kestrel Macro", "Lumen Markets");

	/** Extra move per 100 shares, in the trade's direction. */
	private static final double IMPACT = 0.0006;
	/** How many recent prices count as "the trend". */
	private static final int TREND_WINDOW = 10;

	private static final Logger LOG = LoggerFactory.getLogger(TradeSimulator.class);

	private final KafkaTemplate<String, String> kafka;
	private final JsonMapper json;
	private final MarketBook book;
	private final MarketProperties props;
	private final RandomGenerator random;
	private final Clock clock;
	private final Counter published;
	private final Counter failed;

	@Autowired
	public TradeSimulator(KafkaTemplate<String, String> kafka, JsonMapper json, MarketBook book,
			MarketProperties props, MeterRegistry meters) {
		this(kafka, json, book, props, RandomGenerator.getDefault(), Clock.systemUTC(), meters);
	}

	TradeSimulator(KafkaTemplate<String, String> kafka, JsonMapper json, MarketBook book, MarketProperties props,
			RandomGenerator random, Clock clock, MeterRegistry meters) {
		this.kafka = kafka;
		this.json = json;
		this.book = book;
		this.props = props;
		this.random = random;
		this.clock = clock;
		this.published = counter(meters, "ok");
		this.failed = counter(meters, "failed");
	}

	private static Counter counter(MeterRegistry meters, String result) {
		return Counter.builder("site.market.trades.published").description("Simulated trades sent to Kafka")
				.tag("result", result).register(meters);
	}

	@Scheduled(fixedRateString = "${market.trade-interval:250ms}",
			initialDelayString = "${market.trade-interval:250ms}")
	public void placeTrade() {
		Trade trade = nextTrade();
		// Fire and forget: the next tick places another trade anyway, so a failed send is only logged
		var _ = kafka.send(props.topic(), trade.symbol(), json.writeValueAsString(trade))
				.whenComplete((result, error) -> {
					if (error == null) {
						published.increment();
					} else {
						failed.increment();
						LOG.warn("Could not publish trade {} {}: {}", trade.side(), trade.symbol(), error.toString());
					}
				});
	}

	/** Decides the next trade from the market as currently known. */
	Trade nextTrade() {
		Listing listing = Listing.ALL.get(random.nextInt(Listing.ALL.size()));
		Quote quote = book.quote(listing.symbol());
		double last = quote.last().doubleValue();

		double drift = Math.log(last / listing.openPrice().doubleValue());
		double buyChance = Math.clamp(0.5 + 0.08 * trend(quote.history()) - 2.0 * drift, 0.2, 0.8);
		Side side = random.nextDouble() < buyChance ? Side.BUY : Side.SELL;

		// Mostly small orders, now and then a big one; always whole lots of 10
		int quantity = 10 * (1 + (int) (-Math.log(1 - random.nextDouble()) * 20));

		double direction = side == Side.BUY ? 1 : -1;
		double move = listing.volatility() * random.nextGaussian() + direction * IMPACT * Math.sqrt(quantity / 100.0);
		BigDecimal price = BigDecimal.valueOf(last * Math.exp(move)).setScale(2, RoundingMode.HALF_UP)
				.max(new BigDecimal("0.01"));

		String trader = TRADERS.get(random.nextInt(TRADERS.size()));
		return new Trade(UUID.randomUUID().toString(), listing.symbol(), side, quantity, price, trader,
				clock.instant());
	}

	/** -1 to 1: which way the price has been heading over the last few trades. */
	private static double trend(List<BigDecimal> history) {
		if (history.size() < 2) {
			return 0;
		}
		BigDecimal from = history.get(Math.max(0, history.size() - TREND_WINDOW));
		return Math.signum(history.getLast().compareTo(from));
	}
}
