package com.dylanmcneil.web.security;

import com.dylanmcneil.web.monitoring.AccessLogFilter;
import com.dylanmcneil.web.monitoring.AccessRecorder;
import com.dylanmcneil.web.monitoring.LoginAudit;
import com.dylanmcneil.web.monitoring.PageViewController;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.security.autoconfigure.web.servlet.PathRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

import java.util.function.Supplier;

/**
 * Session-based login for the Angular SPA.
 * <ul>
 *   <li>A single admin account comes from {@code spring.security.user.*}, which are set from
 *       {@code ADMIN_USERNAME} / {@code ADMIN_PASSWORD} (see application.properties).</li>
 *   <li>{@code POST /api/auth/login} (form-encoded {@code username}, {@code password}) returns 204 or 401;
 *       {@code POST /api/auth/logout} returns 204. No redirects: the SPA handles navigation.</li>
 *   <li>CSRF uses the SPA pattern: an {@code XSRF-TOKEN} cookie that Angular's HttpClient echoes back
 *       as the {@code X-XSRF-TOKEN} header on every mutating request. {@code csrf.spa()} writes the cookie
 *       on any response to a request that lacks one. Login and logout clear it, so the SPA re-reads
 *       {@code GET /api/auth/me} afterwards, which also picks up the new token. The cookie is
 *       {@code SameSite=Lax}; it cannot be {@code HttpOnly}, since the SPA has to read it.</li>
 *   <li>Repeated failed logins from one client are refused with 429 for a while
 *       (see {@link LoginAttemptLimiter}).</li>
 *   <li>Every successful login is saved for the admin Overview (see {@link LoginAudit}).</li>
 *   <li>Every response carries a Content-Security-Policy ({@link #CONTENT_SECURITY_POLICY}), Referrer-Policy,
 *       Permissions-Policy and Cross-Origin-Opener/Embedder/Resource-Policy.</li>
 *   <li>Every request is given an id and recorded for the admin Visitors and Journeys tabs, and a visit cookie
 *       ties the requests of one browser session together (see {@link AccessLogFilter}).</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

	/**
	 * Scripts only from this origin: index.html has no inline script (the theme is set by theme-init.js) and the
	 * build does not inline critical CSS, which would add one. Angular adds component styles as inline
	 * {@code <style>} tags, so styles need 'unsafe-inline'. Images may come from any https URL because blog posts
	 * can link them. The market's live feed is same-origin Server-Sent Events, covered by connect-src.
	 */
	static final String CONTENT_SECURITY_POLICY = String.join("; ",
			"default-src 'self'",
			"script-src 'self'",
			"style-src 'self' 'unsafe-inline'",
			"img-src 'self' data: https:",
			"font-src 'self'",
			"connect-src 'self'",
			"object-src 'none'",
			"base-uri 'self'",
			"form-action 'self'",
			"frame-ancestors 'none'");

	static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

	/** The SPA's XSRF-TOKEN cookie, as {@code csrf.spa()} makes it, plus {@code SameSite=Lax}. */
	static CookieCsrfTokenRepository csrfTokenRepository() {
		CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		repository.setCookieCustomizer(cookie -> cookie.sameSite("Lax"));
		return repository;
	}

	@Bean
	@Order(2)
	SecurityFilterChain appSecurity(HttpSecurity http, LoginAttemptLimiter limiter, ClientIp clientIp,
			AccessRecorder recorder, LoginAudit audit, ObjectProvider<Tracer> tracer)
			throws Exception {
		Tracer currentTracer = tracer.getIfAvailable(() -> Tracer.NOOP);
		Supplier<@Nullable String> traceId = () -> {
			Span span = currentTracer.currentSpan();
			return span == null ? null : span.context().traceId();
		};
		http
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/auth/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/messages").permitAll()
						.requestMatchers(HttpMethod.POST, "/api/messages").permitAll()
						.requestMatchers(HttpMethod.DELETE, "/api/messages/*").hasRole("ADMIN")
						.requestMatchers(HttpMethod.GET, "/api/posts", "/api/posts/*", "/api/projects",
								"/api/changelog").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/market", "/api/market/stream", "/api/performance")
								.permitAll()
						.requestMatchers(HttpMethod.POST, PageViewController.PATH).permitAll()
						.requestMatchers("/api/admin/**").hasRole("ADMIN")
						// Default-deny for the API
						.requestMatchers("/api/**").authenticated()
						// Angular bundle, assets, client-side routes (/, /login, ...) and actuator
						// (only health and info are exposed; see management.endpoints.web.exposure.include)
						.anyRequest().permitAll())
				.csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository()))
				.headers(headers -> headers
						.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
						.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
						// No other site's window keeps a handle on ours, and no other site embeds our responses
						.crossOriginOpenerPolicy(coop -> coop.policy(CrossOriginOpenerPolicy.SAME_ORIGIN))
						.crossOriginResourcePolicy(corp -> corp.policy(CrossOriginResourcePolicy.SAME_ORIGIN))
						// Cross-origin isolation without breaking blog posts' images from other sites:
						// "credentialless" loads them without cookies instead of requiring them to opt in (CORP)
						.addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Embedder-Policy", "credentialless"))
						.addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", PERMISSIONS_POLICY)))
				.formLogin(form -> form
						// Setting loginPage stops Spring generating its own /login page, which is the SPA route
						.loginPage("/login")
						.loginProcessingUrl("/api/auth/login")
						.successHandler((request, response, authentication) -> {
							String client = clientIp.of(request);
							limiter.recordSuccess(client);
							audit.record(authentication.getName(), client, request);
							response.setStatus(HttpStatus.NO_CONTENT.value());
						})
						.failureHandler((request, response, _) -> {
							limiter.recordFailure(clientIp.of(request));
							response.sendError(HttpStatus.UNAUTHORIZED.value());
						}))
				.addFilterBefore(new LoginThrottleFilter(limiter, clientIp), UsernamePasswordAuthenticationFilter.class)
				// Not a bean, or Spring Boot would also register it as a servlet filter outside the chain
				.addFilterAfter(new AccessLogFilter(recorder, clientIp::of, traceId), SecurityContextHolderFilter.class)
				.logout(logout -> logout
						.logoutUrl("/api/auth/logout")
						.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
				// 401 instead of a redirect to the login page
				.exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
				// The SPA never needs "redirect back after login", and saving requests would
				// create a session per visitor
				.requestCache(cache -> cache.disable());
		return http.build();
	}

	/** Local-only H2 console: needs frames and its own forms, which don't carry the SPA CSRF header. */
	@Bean
	@Order(1)
	@ConditionalOnBooleanProperty("spring.h2.console.enabled")
	SecurityFilterChain h2ConsoleSecurity(HttpSecurity http) throws Exception {
		http
				.securityMatcher(PathRequest.toH2Console())
				.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
				.csrf(csrf -> csrf.disable())
				.headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
		return http.build();
	}
}
