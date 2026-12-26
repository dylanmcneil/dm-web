package com.dylanmcneil.web.monitoring;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** A stalled market fails the uptime check but not /actuator/health, which Render restarts the app on. */
@SpringBootTest
class StalledMarketHealthTests {

	@Autowired
	WebApplicationContext context;

	@TestConfiguration
	static class StalledMarket {
		@Bean
		HealthIndicator market() {
			return () -> Health.status("STALLED").build();
		}
	}

	@Test
	void failsTheUptimeCheckOnly() throws Exception {
		var mvc = webAppContextSetup(context).apply(springSecurity()).build();
		mvc.perform(get("/actuator/health/uptime")).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.status").value("STALLED"));
		mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
	}
}
