package com.dylanmcneil.web.market;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** End to end against a real (embedded) broker: simulator, then topic, then book, then the public API. */
@SpringBootTest(properties = {"market.enabled=true", "market.trade-interval=20ms"})
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class MarketKafkaTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	MarketBook book;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	@Test
	void simulatedTradesFlowThroughKafkaIntoTheMarket() throws Exception {
		await().atMost(Duration.ofSeconds(30))
				.untilAsserted(() -> assertThat(book.snapshot().trades()).hasSizeGreaterThanOrEqualTo(5));

		mvc.perform(get("/api/market"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quotes.length()").value(Listing.ALL.size()))
				.andExpect(jsonPath("$.quotes[0].symbol").value("NOVA"))
				.andExpect(jsonPath("$.quotes[0].history").isArray())
				.andExpect(jsonPath("$.trades[0].symbol").isString())
				.andExpect(jsonPath("$.trades[0].time").isString());
	}

	@Test
	void streamIsPublic() throws Exception {
		mvc.perform(get("/api/market/stream")).andExpect(request().asyncStarted());
	}
}
