package com.dylanmcneil.web.market;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * A single-node Kafka broker (KRaft, combined broker and controller) inside the app, for hosts with no Kafka of
 * their own, such as Render's free plan. On with {@code market.embedded-broker=true} (and {@code market.enabled}).
 *
 * <p>The broker listens on localhost only and keeps its log in a temporary directory that goes away with the
 * process; {@link TradeStore} keeps the market going across restarts from the trades it saved to the database.
 * Its {@link KafkaConnectionDetails} take the place of {@code spring.kafka.bootstrap-servers}, so the rest of the
 * market does not know the broker is embedded.
 *
 * <p>Sized for a small instance: one thread where Kafka would use several, and small log segments.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty({"market.enabled", "market.embedded-broker"})
public class EmbeddedBrokerConfig {

	private static final Logger LOG = LoggerFactory.getLogger(EmbeddedBrokerConfig.class);

	static final Map<String, String> BROKER_CONFIG = Map.ofEntries(
			// One node, so the internal topics cannot have more than one replica
			Map.entry("offsets.topic.replication.factor", "1"),
			Map.entry("offsets.topic.num.partitions", "1"),
			Map.entry("transaction.state.log.replication.factor", "1"),
			Map.entry("transaction.state.log.min.isr", "1"),
			Map.entry("transaction.state.log.num.partitions", "1"),
			Map.entry("share.coordinator.state.topic.replication.factor", "1"),
			Map.entry("share.coordinator.state.topic.min.isr", "1"),
			Map.entry("group.initial.rebalance.delay.ms", "0"),
			// Small footprint
			Map.entry("num.network.threads", "1"),
			Map.entry("num.io.threads", "1"),
			Map.entry("num.replica.fetchers", "1"),
			Map.entry("num.recovery.threads.per.data.dir", "1"),
			Map.entry("background.threads", "2"),
			Map.entry("log.cleaner.threads", "1"),
			Map.entry("log.cleaner.dedupe.buffer.size", String.valueOf(2 * 1024 * 1024)),
			Map.entry("log.segment.bytes", String.valueOf(8 * 1024 * 1024)),
			Map.entry("offsets.topic.segment.bytes", String.valueOf(8 * 1024 * 1024)),
			Map.entry("log.retention.check.interval.ms", "60000"));

	@Bean(destroyMethod = "close")
	EmbeddedKafka embeddedKafka() throws Exception {
		EmbeddedKafka broker = EmbeddedKafka.start(BROKER_CONFIG);
		LOG.info("Embedded Kafka broker ready on {}", broker.bootstrapServers());
		return broker;
	}

	@Bean
	KafkaConnectionDetails embeddedKafkaConnectionDetails(EmbeddedKafka embeddedKafka) {
		List<String> servers = List.of(embeddedKafka.bootstrapServers());
		return new KafkaConnectionDetails() {
			@Override
			public List<String> getBootstrapServers() {
				return servers;
			}

			@Override
			public String getSecurityProtocol() {
				return "PLAINTEXT";
			}
		};
	}
}
