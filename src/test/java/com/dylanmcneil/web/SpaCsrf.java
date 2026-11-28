package com.dylanmcneil.web;

import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

/**
 * Sends CSRF the way the Angular SPA does: the {@code XSRF-TOKEN} cookie echoed back as the
 * {@code X-XSRF-TOKEN} header. Used instead of spring-security-test's {@code csrf()}, which swaps the
 * application's cookie-based token repository for a session-based one for the rest of the test context.
 */
public final class SpaCsrf {

	private SpaCsrf() {
	}

	public static RequestPostProcessor spaCsrf() {
		return request -> {
			String token = UUID.randomUUID().toString();
			request.setCookies(new Cookie("XSRF-TOKEN", token));
			request.addHeader("X-XSRF-TOKEN", token);
			return request;
		};
	}
}
