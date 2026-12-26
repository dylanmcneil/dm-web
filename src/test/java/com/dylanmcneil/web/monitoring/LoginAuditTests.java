package com.dylanmcneil.web.monitoring;

import com.dylanmcneil.web.monitoring.LoginAudit.Login;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.security.user.name=admin",
		"spring.security.user.password=audit-secret"
})
class LoginAuditTests {

	private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcClient jdbc;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		jdbc.sql("delete from admin_login").update();
	}

	private static MockHttpServletRequestBuilder login(String password) {
		return post("/api/auth/login").with(spaCsrf()).with(request -> {
			request.setRemoteAddr("203.0.113.40");
			return request;
		}).header(AccessLogFilter.COUNTRY_HEADER, "GB").header(HttpHeaders.USER_AGENT, "TestBrowser/1.0")
				.param("username", "admin").param("password", password);
	}

	private LoginAudit at(Instant now) {
		return new LoginAudit(jdbc, Duration.ofDays(365), Clock.fixed(now, ZoneOffset.UTC));
	}

	@Test
	void recordsSuccessfulLoginsOnly() throws Exception {
		mvc.perform(login("wrong")).andExpect(status().isUnauthorized());
		mvc.perform(login("audit-secret")).andExpect(status().isNoContent());

		mvc.perform(get("/api/admin/logins").with(user("admin").roles("ADMIN")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].username").value("admin"))
				.andExpect(jsonPath("$[0].ip").value("203.0.113.40"))
				.andExpect(jsonPath("$[0].country").value("GB"))
				.andExpect(jsonPath("$[0].userAgent").value("TestBrowser/1.0"))
				.andExpect(jsonPath("$[0].at").isString());
	}

	@Test
	void onlyTheAdminSeesTheAudit() throws Exception {
		mvc.perform(get("/api/admin/logins")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/logins").with(user("someone").roles("USER"))).andExpect(status().isForbidden());
	}

	@Test
	void savesWhateverTheClientSends() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader(HttpHeaders.USER_AGENT, "a\0" + "b".repeat(600));
		at(NOW).record("n".repeat(100), "1".repeat(60), request);

		Login saved = at(NOW).logins(null).getFirst();
		assertThat(saved.at().toInstant()).isEqualTo(NOW);
		assertThat(saved.username()).hasSize(80);
		assertThat(saved.ip()).hasSize(45);
		assertThat(saved.country()).isNull();
		assertThat(saved.userAgent()).startsWith("ab").hasSize(499);
	}

	@Test
	void listsTheLatestFirstAPageAtATime() {
		for (int i = 0; i <= LoginAudit.PAGE; i++) {
			at(NOW.plusSeconds(i)).record("admin", "ip-" + i, new MockHttpServletRequest());
		}
		List<Login> latest = at(NOW).logins(null);
		assertThat(latest).hasSize(LoginAudit.PAGE);
		assertThat(latest.getFirst().ip()).isEqualTo("ip-" + LoginAudit.PAGE);
		assertThat(at(NOW).logins(latest.getLast().id())).extracting(Login::ip).containsExactly("ip-0");
	}

	@Test
	void deletesLoginsPastTheRetention() {
		at(NOW.minus(Duration.ofDays(366))).record("admin", "old", new MockHttpServletRequest());
		at(NOW.minus(Duration.ofDays(364))).record("admin", "recent", new MockHttpServletRequest());
		at(NOW).deleteExpired();
		assertThat(at(NOW).logins(null)).extracting(Login::ip).containsExactly("recent");
	}

	@Test
	void aDatabaseFailureDoesNotStopTheLogin() {
		JdbcClient broken = mock(JdbcClient.class);
		when(broken.sql(anyString())).thenThrow(new DataAccessResourceFailureException("down"));
		LoginAudit audit = new LoginAudit(broken, Duration.ofDays(365));
		assertThatCode(() -> audit.record("admin", "203.0.113.41", new MockHttpServletRequest()))
				.doesNotThrowAnyException();
	}

	@Test
	void aHangingDatabaseDoesNotHoldUpTheLogin() {
		CountDownLatch never = new CountDownLatch(1);
		JdbcClient hanging = mock(JdbcClient.class);
		when(hanging.sql(anyString())).thenAnswer(_ -> {
			never.await();
			throw new IllegalStateException("released");
		});
		LoginAudit audit = new LoginAudit(hanging, Duration.ofDays(365));
		assertTimeoutPreemptively(LoginAudit.SAVE_TIMEOUT.plusSeconds(8),
				() -> audit.record("admin", "203.0.113.42", new MockHttpServletRequest()));
		never.countDown();
	}
}
