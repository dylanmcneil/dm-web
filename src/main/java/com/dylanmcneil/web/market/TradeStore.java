package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Saved;
import com.dylanmcneil.web.market.Trade.Side;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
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

/**
 * Keeps every trade in the database ({@code market_trade}), so the market outlives the broker. On startup, before
 * Kafka listeners and the simulator start, it rebuilds the {@link MarketBook} from the stored trades; the market
 * then carries on from its last prices instead of reopening.
 *
 * <p>Needed because the embedded broker's log is gone after a restart (and Render's free plan restarts the app
 * whenever it has been idle). On with {@code market.store-trades} (the default).
 */
@Component
@ConditionalOnBooleanProperty({"market.enabled", "market.store-trades"})
public class TradeStore implements SmartInitializingSingleton {

	private static final Logger LOG = LoggerFactory.getLogger(TradeStore.class);

	private final JdbcClient jdbc;
	private final MarketBook book;
	private final MarketProperties props;
	private final Clock clock;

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

	/** Saves a trade. A trade already stored (read twice off Kafka) is left as it is. */
	public void save(Trade trade) {
		try {
			jdbc.sql("""
					insert into market_trade (id, symbol, side, quantity, price, trader, traded_at)
					values (?, ?, ?, ?, ?, ?, ?)""")
					.params(trade.id(), trade.symbol(), trade.side().name(), trade.quantity(), trade.price(),
							trade.trader(), OffsetDateTime.ofInstant(trade.time(), ZoneOffset.UTC))
					.update();
		} catch (DuplicateKeyException e) {
			// Already stored
		} catch (DataAccessException e) {
			// The market keeps running on Kafka; this trade just won't survive a restart
			LOG.warn("Could not save trade {}: {}", trade.id(), e.getMostSpecificCause().toString());
		}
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

	/** Deletes trades older than {@code market.stored-for}. */
	@Scheduled(fixedRateString = "PT15M", initialDelayString = "PT1M")
	public void prune() {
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
