package com.dylanmcneil.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Refuses {@code POST /api/auth/login} with 429 while {@link LoginAttemptLimiter} is blocking the client,
 * before the password is even checked. Runs after the CSRF filter, so forged requests never count.
 */
class LoginThrottleFilter extends OncePerRequestFilter {

	static final String LOGIN_URL = "/api/auth/login";

	private static final RequestMatcher LOGIN = PathPatternRequestMatcher.withDefaults()
			.matcher(HttpMethod.POST, LOGIN_URL);

	private final LoginAttemptLimiter limiter;
	private final ClientIp clientIp;

	LoginThrottleFilter(LoginAttemptLimiter limiter, ClientIp clientIp) {
		this.limiter = limiter;
		this.clientIp = clientIp;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !LOGIN.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Duration wait = limiter.retryAfter(clientIp.of(request));
		if (!wait.isZero()) {
			limiter.recordThrottled();
			// Round up so clients never retry a second too early
			response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(wait.toSeconds() + 1));
			response.sendError(HttpStatus.TOO_MANY_REQUESTS.value());
			return;
		}
		chain.doFilter(request, response);
	}
}
