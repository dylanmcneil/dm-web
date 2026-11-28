package com.dylanmcneil.web.market;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code market.*} settings.
 *
 * @param enabled       turns the whole market on; it needs a Kafka broker ({@code spring.kafka.bootstrap-servers})
 * @param embeddedBroker runs a single-node Kafka broker inside the app instead of connecting to one (see
 *                       {@link EmbeddedBrokerConfig}); trades then last only until the app restarts
 * @param topic         the Kafka topic trades are published to and read from
 * @param simulate      whether this instance runs the simulated traders, or only shows trades others publish
 * @param tradeInterval how often the simulated traders place a trade
 * @param retention     how long Kafka keeps trades; a restarted instance rebuilds the market by replaying them
 * @param historySize   how many recent prices each quote keeps for its chart
 * @param recentTrades  how many trades the snapshot includes
 * @param storeTrades   whether trades are saved to the database (see {@link TradeStore}) and the market restored
 *                      from them on startup
 * @param storedFor     how long saved trades are kept
 */
@ConfigurationProperties("market")
public record MarketProperties(
		@DefaultValue("false") boolean enabled,
		@DefaultValue("false") boolean embeddedBroker,
		@DefaultValue("market.trades") String topic,
		@DefaultValue("true") boolean simulate,
		@DefaultValue("250ms") Duration tradeInterval,
		@DefaultValue("1h") Duration retention,
		@DefaultValue("120") int historySize,
		@DefaultValue("25") int recentTrades,
		@DefaultValue("true") boolean storeTrades,
		@DefaultValue("1d") Duration storedFor) {
}
