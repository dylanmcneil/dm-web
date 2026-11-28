package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Saved;
import com.dylanmcneil.web.market.Trade.Side;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Keeps every trade in the database ({@code market_trade}), so the market outlives the broker. On startup, before
 * Kafka listeners and the simulator start, it rebuilds the {@link MarketBook} from the stored trades; the market
 * then carries on from its last prices instead of reopening.
 *
 * <p>Needed because the embedded broker's log is gone after a restart (and Render's free plan restarts the app
 * whenever it has been idle). On with {@code market.store-trades} (the default).
 *
 * <p>{@link #save} only queues the trade; {@link #flush} writes the queue every {@code market.store-interval} as one
 * batch and then prunes old trades, so the Kafka consumer never waits on the database and the market costs one
 * transaction per flush rather than one per trade (four a second). In production the interval is an hour: the
 * database is serverless and sleeps after 5 idle minutes, and writing more often would keep it awake all month.
 * If the database falls behind and the queue fills, new trades are not saved: the market runs on Kafka regardless,
 * and a restart then reopens from slightly older prices.
 */
@Component
@ConditionalOnBooleanProperty({"market.enabled", "market.store-trades"})
public class TradeStore implements SmartInitializingSingleton {

	/** About 80 minutes of trades at the default four a second, so an hourly flush never finds it full. */
	static final int QUEUE_CAPACITY = 20_000;

	/** A trade already stored (read twice off Kafka) is left as it is. */
	private static final String INSERT = """
			insert into market_trade (id, symbol, side, quantity, price, trader, traded_at)
			values (?, ?, ?, ?, ?, ?, ?)
			on conflict do nothing""";

	private static final Logger LOG = LoggerFactory.getLogger(TradeStore.class);

	private final JdbcClient jdbc;
	private final MarketBook book;
	private final MarketProperties props;
	private final Clock clock;
	private final BlockingQueue<Trade> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
	/** Set once a full queue has been logged, so it is logged once per stall rather than for every trade. */
	private volatile boolean warnedFull;

	@Autowired
	public TradeStore(JdbcClient jdbc, MarketBook book, MarketProperties props) {
		this(jdbc, book, props, Clock.systemUTC());
	}

	TradeStore(JdbcClient jdbc, MarketBook book, MarketProperties props, Clock clock) {
		this.jdbc = jdbc;
		this.book = book;
		this.props = props;
		this.clock = clock;
	}

	/** Queues a trade for the next {@link #flush}. */
	public void save(Trade trade) {
		if (!queue.offer(trade) && !warnedFull) {
			warnedFull = true;
			LOG.warn("Trade queue full ({} trades): new trades are not being saved", QUEUE_CAPACITY);
		}
	}

	/**
	 * Writes the queued trades as one batch, then prunes. Also runs on shutdown, so a clean restart loses none. Does
	 * nothing, not even the prune, when no trades are queued, so an idle market leaves the database alone.
	 */
	@Scheduled(fixedDelayString = "${market.store-interval:2s}", initialDelayString = "${market.store-interval:2s}")
	@PreDestroy
	public synchronized void flush() {
		List<Trade> batch = new ArrayList<>();
		queue.drainTo(batch);
		if (batch.isEmpty()) {
			return;
		}
		warnedFull = false;
		try {
			JdbcClient.BatchSpec insert = jdbc.sql(INSERT).batch();
			for (Trade trade : batch) {
				insert.entry(List.of(trade.id(), trade.symbol(), trade.side().name(), trade.quantity(), trade.price(),
						trade.trader(), OffsetDateTime.ofInstant(trade.time(), ZoneOffset.UTC)));
			}
			insert.update();
		} catch (DataAccessException e) {
			// The market keeps running on Kafka; these trades just won't survive a restart
			LOG.warn("Could not save {} trades: {}", batch.size(), e.getMostSpecificCause().toString());
			return;
		}
		prune();
	}

	/** Runs once every singleton exists, which is before listeners and scheduled tasks start. */
	@Override
	public void afterSingletonsInstantiated() {
		try {
			restore();
		} catch (DataAccessException e) {
			LOG.warn("Could not restore the market from saved trades, opening afresh: {}",
					e.getMostSpecificCause().toString());
		}
	}

	/** Rebuilds the book from the stored trades. */
	void restore() {
		Map<String, List<BigDecimal>> prices = new HashMap<>();
		jdbc.sql("""
				select symbol, price from (
					select symbol, price,
						row_number() over (partition by symbol order by traded_at desc, id desc) as n
					from market_trade) recent
				where n <= ?
				order by symbol, n desc""")
				.param(props.historySize())
				.query((rs, i) -> prices.computeIfAbsent(rs.getString("symbol"), s -> new ArrayList<>())
						.add(rs.getBigDecimal("price")))
				.list();

		List<Saved> saved = jdbc.sql("""
				select symbol, count(*) as trades, sum(quantity) as volume, max(price) as high, min(price) as low
				from market_trade group by symbol""")
				.query((rs, i) -> new Saved(rs.getString("symbol"), rs.getLong("trades"), rs.getLong("volume"),
						rs.getBigDecimal("high"), rs.getBigDecimal("low"),
						prices.getOrDefault(rs.getString("symbol"), List.of())))
				.list();

		List<Trade> recent = jdbc.sql("""
				select id, symbol, side, quantity, price, trader, traded_at
				from market_trade order by traded_at desc, id desc limit ?""")
				.param(props.recentTrades())
				.query((rs, i) -> trade(rs))
				.list();

		if (recent.isEmpty()) {
			return;
		}
		book.restore(saved, recent);
		LOG.info("Restored the market from {} saved trades", saved.stream().mapToLong(Saved::trades).sum());
	}

	/** Deletes trades older than {@code market.stored-for}; part of each {@link #flush}, so it wakes nothing alone. */
	void prune() {
		OffsetDateTime cutoff = OffsetDateTime.now(clock).minus(props.storedFor());
		try {
			int deleted = jdbc.sql("delete from market_trade where traded_at < ?").param(cutoff).update();
			if (deleted > 0) {
				LOG.debug("Pruned {} trades older than {}", deleted, cutoff);
			}
		} catch (DataAccessException e) {
			LOG.warn("Could not prune saved trades: {}", e.getMostSpecificCause().toString());
		}
	}

	private static Trade trade(ResultSet rs) throws SQLException {
		return new Trade(rs.getString("id"), rs.getString("symbol"), Side.valueOf(rs.getString("side")),
				rs.getInt("quantity"), rs.getBigDecimal("price"), rs.getString("trader"),
				rs.getObject("traded_at", OffsetDateTime.class).toInstant());
	}
}
