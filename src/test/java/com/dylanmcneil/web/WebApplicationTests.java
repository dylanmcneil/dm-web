package com.dylanmcneil.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class WebApplicationTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	@Qualifier("applicationTaskExecutor")
	AsyncTaskExecutor taskExecutor;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	@Test
	void flywaySeedIsListed() throws Exception {
		mvc.perform(get("/api/messages"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.author == 'Dylan')]").exists());
	}

	@Test
	void createsMessage() throws Exception {
		mvc.perform(post("/api/messages").with(spaCsrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"author\":\"Test\",\"body\":\"Hi there\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.body").value("Hi there"));
	}

	@Test
	void rejectsBlankMessage() throws Exception {
		mvc.perform(post("/api/messages").with(spaCsrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"author\":\"\",\"body\":\"\"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void unknownApiPathNeedsLoginThenIs404() throws Exception {
		mvc.perform(get("/api/nope")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/nope").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
	}

	/** The market needs Kafka, so it is off unless market.enabled is set. */
	@Test
	void marketIsOffByDefault() throws Exception {
		mvc.perform(get("/api/market")).andExpect(status().isNotFound());
	}

	@Test
	void healthIsPublic() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isOk());
		mvc.perform(get("/actuator/info")).andExpect(status().isOk());
	}

	/** spring.threads.virtual.enabled: Boot's executors (and Tomcat's request threads) are virtual. */
	@Test
	void runsOnVirtualThreads() throws Exception {
		assertThat(taskExecutor.submit(() -> Thread.currentThread().isVirtual()).get()).isTrue();
	}

	/** The site footer and the deploy pipeline both read these. */
	@Test
	void infoReportsBuildVersion() throws Exception {
		mvc.perform(get("/actuator/info"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.build.version").isNotEmpty())
				.andExpect(jsonPath("$.build.commit").isNotEmpty())
				.andExpect(jsonPath("$.build.time").isNotEmpty());
	}
}
