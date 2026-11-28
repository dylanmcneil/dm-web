package com.dylanmcneil.web.market;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The virtual stock market, all of it driven by Kafka:
 * <ol>
 *   <li>{@link TradeSimulator} plays a crowd of traders and publishes each {@link Trade} to the trades topic.</li>
 *   <li>{@link TradeConsumer} reads the topic and applies every trade to the {@link MarketBook}, the only place
 *       prices live. On startup it replays the topic, so the market survives restarts.</li>
 *   <li>{@link TradeStore} saves each trade to the database and restores the book from it on startup, for brokers
 *       (like the embedded one) whose log does not outlive the app.</li>
 *   <li>{@link MarketController} serves the book and streams each trade to browsers (Server-Sent Events).</li>
 * </ol>
 * Off unless {@code market.enabled=true}, because it needs a broker.
 */
@Configuration
@ConditionalOnBooleanProperty("market.enabled")
@EnableConfigurationProperties(MarketProperties.class)
@EnableScheduling
public class MarketConfig {

	/** Created on startup if missing. Partitioned by symbol, so each stock's trades stay in order. */
	@Bean
	NewTopic tradesTopic(MarketProperties props) {
		return TopicBuilder.name(props.topic())
				.partitions(3)
				.config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(props.retention().toMillis()))
				.build();
	}
}
