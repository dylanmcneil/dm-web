package com.dylanmcneil.web.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sessions and rate-limit counts are kept in the database, so they outlive the app (H2 locally, Postgres in CI).
 * A new limiter or a new request over the same database stands in for the app after a restart.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
		"spring.security.user.name=admin",
		"spring.security.user.password=persist-secret"
})
class PersistentStateTests {

	static final Instant NOW = Instant.parse("2026-11-28T12:00:00Z");

	@Autowired
	JdbcClient jdbc;

	@Autowired
	JdbcLimiterStore store;

	@LocalServerPort
	int port;

	@BeforeEach
	void clear() {
		jdbc.sql("delete from rate_limit").update();
	}

	LoginAttemptLimiter limiter(Instant now) {
		return new LoginAttemptLimiter(Clock.fixed(now, ZoneOffset.UTC), new SimpleMeterRegistry(), store);
	}

	@Test
	void failedLoginsSurviveARestart() {
		LoginAttemptLimiter before = limiter(NOW);
		for (int i = 0; i < LoginAttemptLimiter.MAX_FAILURES; i++) {
			before.recordFailure("203.0.113.9");
		}

		LoginAttemptLimiter after = limiter(NOW.plusSeconds(60));
		assertThat(after.retryAfter("203.0.113.9")).isEqualTo(LoginAttemptLimiter.WINDOW.minusSeconds(60));
		assertThat(after.retryAfter("198.51.100.1")).isZero();
	}

	@Test
	void aSuccessfulLoginClearsTheStoredCount() {
		LoginAttemptLimiter limiter = limiter(NOW);
		limiter.recordFailure("203.0.113.9");
		limiter.recordSuccess("203.0.113.9");
		assertThat(jdbc.sql("select count(*) from rate_limit where bucket = 'login'").query(Long.class).single())
				.isZero();
	}

	@Test
	void expiredCountsAreDeletedAsNewOnesAreWritten() {
		limiter(NOW).recordFailure("203.0.113.9");
		limiter(NOW.plus(LoginAttemptLimiter.WINDOW)).recordFailure("198.51.100.1");
		assertThat(jdbc.sql("select client from rate_limit where bucket = 'login'").query(String.class).list())
				.containsExactly("198.51.100.1");
	}

	@Test
	void aWindowStartsAgainOnceItEnds() {
		FixedWindowLimiter limiter = new FixedWindowLimiter("test", 1, Duration.ofMinutes(1),
				Clock.fixed(NOW, ZoneOffset.UTC), store);
		limiter.record("a");
		assertThat(limiter.retryAfter("a")).isEqualTo(Duration.ofMinutes(1));

		FixedWindowLimiter later = new FixedWindowLimiter("test", 1, Duration.ofMinutes(1),
				Clock.fixed(NOW.plusSeconds(61), ZoneOffset.UTC), store);
		assertThat(later.retryAfter("a")).isZero();
		later.record("a");
		assertThat(later.retryAfter("a")).isEqualTo(Duration.ofMinutes(1));
	}

	@Test
	void aSignedInSessionIsStoredAndStillWorksFromTheDatabase() {
		RestClient http = RestClient.create("http://localhost:" + port);

		ResponseEntity<Void> me = http.get().uri("/api/auth/me").retrieve().toBodilessEntity();
		String xsrf = cookie(me.getHeaders(), "XSRF-TOKEN");

		var form = new LinkedMultiValueMap<String, String>();
		form.add("username", "admin");
		form.add("password", "persist-secret");
		ResponseEntity<Void> login = http.post().uri("/api/auth/login")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.header(HttpHeaders.COOKIE, "XSRF-TOKEN=" + xsrf)
				.header("X-XSRF-TOKEN", xsrf)
				.body(form)
				.retrieve().toBodilessEntity();
		assertThat(login.getStatusCode().value()).isEqualTo(204);
		String session = login.getHeaders().get(HttpHeaders.SET_COOKIE).stream()
				.filter(c -> c.startsWith("SESSION=") || c.startsWith("JSESSIONID="))
				.findFirst().orElseThrow().split(";", 2)[0];

		assertThat(jdbc.sql("select count(*) from spring_session where principal_name = 'admin'")
				.query(Long.class).single()).isPositive();

		String body = http.get().uri("/api/auth/me").header(HttpHeaders.COOKIE, session)
				.retrieve().body(String.class);
		assertThat(body).contains("\"authenticated\":true");
	}

	private static String cookie(HttpHeaders headers, String name) {
		List<String> cookies = headers.get(HttpHeaders.SET_COOKIE);
		assertThat(cookies).isNotNull();
		return cookies.stream().filter(c -> c.startsWith(name + "="))
				.findFirst().orElseThrow().split(";", 2)[0].substring(name.length() + 1);
	}
}
