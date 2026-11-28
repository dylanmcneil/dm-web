package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.filter.ServerHttpObservationFilter;

import java.time.Instant;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class ObservabilityTests {

	private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

	@Autowired
	WebApplicationContext context;

	@Autowired
	ObservationRegistry observations;

	@Autowired
	MeterRegistry meters;

	@Autowired
	ServerHistory history;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		// The filter Spring Boot registers in the servlet container, which MockMvc leaves out: it measures and
		// traces each request, ahead of Spring Security
		mvc = MockMvcBuilders.webAppContextSetup(context)
				.addFilters(new ServerHttpObservationFilter(observations))
				.apply(springSecurity())
				.build();
	}

	private static RequestPostProcessor from(String ip) {
		return request -> {
			request.setRemoteAddr(ip);
			return request;
		};
	}

	@Test
	void theRequestIdIsTheTraceId() throws Exception {
		mvc.perform(get("/api/posts"))
				.andExpect(status().isOk())
				.andExpect(header().string(AccessLogFilter.REQUEST_ID_HEADER, matchesPattern("[0-9a-f]{32}")));
		// Not traced, so a random id instead
		mvc.perform(get("/actuator/health"))
				.andExpect(header().string(AccessLogFilter.REQUEST_ID_HEADER, matchesPattern("[0-9a-f-]{36}")));
	}

	@Test
	void metricsTabSummarisesRequestsButNotHealthChecks() throws Exception {
		mvc.perform(get("/api/posts")).andExpect(status().isOk());
		mvc.perform(get("/api/posts/{slug}", "no-such-post")).andExpect(status().isNotFound());
		mvc.perform(get("/actuator/health")).andExpect(status().isOk());

		mvc.perform(get("/api/admin/metrics").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.uptimeSeconds").isNumber())
				.andExpect(jsonPath("$.jvm.heapUsed").isNumber())
				.andExpect(jsonPath("$.jvm.threads").isNumber())
				.andExpect(jsonPath("$.database.max").isNumber())
				.andExpect(jsonPath("$.server.endpoints[*].name", hasItem("GET /api/posts")))
				.andExpect(jsonPath("$.server.endpoints[?(@.name == 'GET /api/posts/{slug}')].clientErrors",
						hasItem(org.hamcrest.Matchers.greaterThanOrEqualTo(1))))
				.andExpect(jsonPath("$.server.endpoints[*].name", not(hasItem(
						org.hamcrest.Matchers.containsString("/actuator")))))
				.andExpect(jsonPath("$.site.logins").isMap())
				.andExpect(jsonPath("$.market").doesNotExist());
	}

	@Test
	void performanceIsPublicAndOnlyAboutTheMachine() throws Exception {
		history.sample();
		mvc.perform(get("/api/performance"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.startedAt").isString())
				.andExpect(jsonPath("$.now.at").isString())
				.andExpect(jsonPath("$.now.jvm.heapUsed").isNumber())
				.andExpect(jsonPath("$.now.jvm.threads").isNumber())
				.andExpect(jsonPath("$.now.database.max").isNumber())
				.andExpect(jsonPath("$.samples[-1].jvm.threads").isNumber())
				.andExpect(jsonPath("$.now.server").doesNotExist())
				.andExpect(jsonPath("$.now.client").doesNotExist())
				.andExpect(jsonPath("$.now.site").doesNotExist())
				.andExpect(jsonPath("$.now.uptimeSeconds").doesNotExist());

		// Only the samples newer than the page's latest
		mvc.perform(get("/api/performance").param("since", Instant.now().plusSeconds(60).toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.samples").isEmpty())
				.andExpect(jsonPath("$.now.jvm.heapUsed").isNumber());

		// Polled every few seconds, so not one of the requests the Metrics tab counts
		mvc.perform(get("/api/admin/metrics").with(ADMIN))
				.andExpect(jsonPath("$.server.endpoints[*].name", not(hasItem("GET /api/performance"))));
	}

	@Test
	void metricsAreAdminOnly() throws Exception {
		mvc.perform(get("/api/admin/metrics")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/metrics").with(user("someone").roles("USER"))).andExpect(status().isForbidden());
	}

	@Test
	void healthDetailsAreForTheAdminOnly() throws Exception {
		mvc.perform(get("/actuator/health"))
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components").doesNotExist());
		mvc.perform(get("/actuator/health").with(ADMIN))
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components.db.status").value("UP"));
	}

	@Test
	void countsLoginsAndGuestbookPosts() throws Exception {
		double failures = meters.get("site.logins").tag("outcome", "failure").counter().count();
		mvc.perform(post("/api/auth/login").with(spaCsrf()).with(from("198.51.100.40"))
						.param("username", "admin").param("password", "wrong"))
				.andExpect(status().isUnauthorized());
		assertThat(meters.get("site.logins").tag("outcome", "failure").counter().count()).isEqualTo(failures + 1);

		double saved = meters.get("site.guestbook.posts").tag("outcome", "saved").counter().count();
		double honeypot = meters.get("site.guestbook.posts").tag("outcome", "honeypot").counter().count();
		mvc.perform(post("/api/messages").with(spaCsrf()).with(from("198.51.100.41"))
						.contentType(MediaType.APPLICATION_JSON).content("{\"author\":\"A\",\"body\":\"Hi\"}"))
				.andExpect(status().isCreated());
		mvc.perform(post("/api/messages").with(spaCsrf()).with(from("198.51.100.41"))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"author\":\"B\",\"body\":\"Buy\",\"website\":\"spam.example\"}"))
				.andExpect(status().isCreated());
		assertThat(meters.get("site.guestbook.posts").tag("outcome", "saved").counter().count()).isEqualTo(saved + 1);
		assertThat(meters.get("site.guestbook.posts").tag("outcome", "honeypot").counter().count())
				.isEqualTo(honeypot + 1);

		mvc.perform(get("/api/admin/metrics").with(ADMIN))
				.andExpect(jsonPath("$.site.logins.failure").isNumber())
				.andExpect(jsonPath("$.site.guestbook.saved").isNumber());
	}
}
