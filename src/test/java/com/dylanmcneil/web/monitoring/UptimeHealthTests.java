package com.dylanmcneil.web.monitoring;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** The group the Uptime check workflow polls is public and answers without the market (and so without "market"). */
@SpringBootTest
class UptimeHealthTests {

	@Autowired
	WebApplicationContext context;

	@Test
	void uptimeGroupIsPublicAndUp() throws Exception {
		webAppContextSetup(context).apply(springSecurity()).build()
				.perform(get("/actuator/health/uptime"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components").doesNotExist());
	}
}
