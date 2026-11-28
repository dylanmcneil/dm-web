package com.dylanmcneil.web.security;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.security.user.name=" + AuthSecurityTests.USERNAME,
		"spring.security.user.password=" + AuthSecurityTests.PASSWORD
})
class AuthSecurityTests {

	static final String USERNAME = "admin";
	static final String PASSWORD = "test-secret";

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	@Test
	void anonymousStatusAlsoIssuesCsrfCookie() throws Exception {
		mvc.perform(get("/api/auth/me"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.authenticated").value(false))
				.andExpect(jsonPath("$.admin").value(false))
				.andExpect(cookie().exists("XSRF-TOKEN"))
				.andExpect(cookie().httpOnly("XSRF-TOKEN", false))
				.andExpect(cookie().sameSite("XSRF-TOKEN", "Lax"));
	}

	@Test
	void loginWithWrongPasswordIs401() throws Exception {
		mvc.perform(post("/api/auth/login").with(spaCsrf()).param("username", USERNAME).param("password", "nope"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void loginWithoutCsrfTokenIs403() throws Exception {
		mvc.perform(post("/api/auth/login").param("username", USERNAME).param("password", PASSWORD))
				.andExpect(status().isForbidden());
	}

	@Test
	void loginThenMeThenLogout() throws Exception {
		MockHttpSession session = login();

		mvc.perform(get("/api/auth/me").session(session))
				.andExpect(status().isOk())
				.andExpect(cookie().exists("XSRF-TOKEN"))
				.andExpect(jsonPath("$.authenticated").value(true))
				.andExpect(jsonPath("$.username").value(USERNAME))
				.andExpect(jsonPath("$.admin").value(true));

		mvc.perform(post("/api/auth/logout").with(spaCsrf()).session(session))
				.andExpect(status().isNoContent());
		assertThat(session.isInvalid()).isTrue();

		mvc.perform(get("/api/auth/me"))
				.andExpect(jsonPath("$.authenticated").value(false));
	}

	/** The real SPA round trip: XSRF-TOKEN cookie echoed back as the X-XSRF-TOKEN header. */
	@Test
	void csrfCookieEchoedAsHeaderIsAccepted() throws Exception {
		Cookie xsrf = mvc.perform(get("/api/auth/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
		assertThat(xsrf).isNotNull();

		mvc.perform(post("/api/messages").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())
						.contentType(MediaType.APPLICATION_JSON).content("{\"author\":\"Spa\",\"body\":\"hi\"}"))
				.andExpect(status().isCreated());

		mvc.perform(post("/api/messages").cookie(xsrf).header("X-XSRF-TOKEN", "forged")
						.contentType(MediaType.APPLICATION_JSON).content("{\"author\":\"Spa\",\"body\":\"hi\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void onlyAdminCanDeleteMessages() throws Exception {
		long id = createMessage();

		mvc.perform(delete("/api/messages/{id}", id).with(spaCsrf()))
				.andExpect(status().isUnauthorized());
		mvc.perform(delete("/api/messages/{id}", id).with(spaCsrf()).with(user("someone").roles("USER")))
				.andExpect(status().isForbidden());

		MockHttpSession admin = login();
		mvc.perform(delete("/api/messages/{id}", id).with(spaCsrf()).session(admin))
				.andExpect(status().isNoContent());
		mvc.perform(delete("/api/messages/{id}", id).with(spaCsrf()).session(admin))
				.andExpect(status().isNotFound());
		mvc.perform(get("/api/messages"))
				.andExpect(jsonPath("$[?(@.id == " + id + ")]").doesNotExist());
	}

	@Test
	void anonymousVisitsDoNotCreateSessions() throws Exception {
		MvcResult denied = mvc.perform(get("/api/nope")).andExpect(status().isUnauthorized()).andReturn();
		assertThat(denied.getRequest().getSession(false)).isNull();

		MvcResult posted = mvc.perform(post("/api/messages").with(spaCsrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"author\":\"Guest\",\"body\":\"hello\"}"))
				.andExpect(status().isCreated()).andReturn();
		assertThat(posted.getRequest().getSession(false)).isNull();
	}


	@Test
	void repeatedFailuresFromOneClientAreThrottled() throws Exception {
		RequestPostProcessor attacker = request -> {
			request.setRemoteAddr("203.0.113.7");
			return request;
		};
		for (int i = 0; i < LoginAttemptLimiter.MAX_FAILURES; i++) {
			mvc.perform(post("/api/auth/login").with(spaCsrf()).with(attacker)
							.param("username", USERNAME).param("password", "guess-" + i))
					.andExpect(status().isUnauthorized());
		}

		// Even the right password is refused while the client is blocked
		mvc.perform(post("/api/auth/login").with(spaCsrf()).with(attacker)
						.param("username", USERNAME).param("password", PASSWORD))
				.andExpect(status().isTooManyRequests())
				.andExpect(header().exists("Retry-After"));

		// Other clients can still log in
		login();
	}

	private MockHttpSession login() throws Exception {
		MvcResult result = mvc.perform(post("/api/auth/login").with(spaCsrf())
						.param("username", USERNAME).param("password", PASSWORD))
				.andExpect(status().isNoContent())
				.andReturn();
		// Login clears the CSRF cookie; the SPA's follow-up GET /api/auth/me is issued a fresh one
		Cookie cleared = result.getResponse().getCookie("XSRF-TOKEN");
		assertThat(cleared).isNotNull();
		assertThat(cleared.getMaxAge()).isZero();
		MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
		assertThat(session).isNotNull();
		return session;
	}

	private long createMessage() throws Exception {
		String json = mvc.perform(post("/api/messages").with(spaCsrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"author\":\"Spammer\",\"body\":\"buy now\"}"))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(json, "$.id")).longValue();
	}
}
