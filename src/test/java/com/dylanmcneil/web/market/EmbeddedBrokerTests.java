package com.dylanmcneil.web.market;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The market on its own in-process broker, with no spring.kafka.bootstrap-servers: as on Render. */
@SpringBootTest(properties = {"market.enabled=true", "market.embedded-broker=true", "market.trade-interval=20ms",
		"spring.kafka.bootstrap-servers=nowhere.invalid:9092"})
class EmbeddedBrokerTests {

	@Autowired
	EmbeddedKafka broker;

	@Autowired
	KafkaConnectionDetails connection;

	@Autowired
	MarketBook book;

	@Autowired
	DataSource dataSource;

	@Test
	void marketRunsOnTheEmbeddedBroker() {
		assertThat(connection.getBootstrapServers()).containsExactly(broker.bootstrapServers());
		assertThat(connection.getSecurityProtocol()).isEqualTo("PLAINTEXT");

		await().atMost(Duration.ofSeconds(30))
				.untilAsserted(() -> assertThat(book.snapshot().trades()).hasSizeGreaterThanOrEqualTo(5));
		// ...and saved, so they outlive the broker
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
				JdbcClient.create(dataSource).sql("select count(*) from market_trade").query(Long.class).single())
				.isGreaterThanOrEqualTo(5));
	}
}
