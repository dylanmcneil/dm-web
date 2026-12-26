package com.dylanmcneil.web.monitoring;

import com.dylanmcneil.web.monitoring.AccessLogEntry.Request;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Traces each request: gives it an id (the {@code X-Request-Id} response header, and the {@code requestId} of
 * every log line written while handling it), then records who made it and where they came from with
 * {@link AccessRecorder}. The id is the request's OpenTelemetry trace id, so the same id finds it in the Visitors
 * and Logs tabs and in a tracing backend.
 * <p>
 * It runs inside the Spring Security chain, just after the security context is loaded, so it sees the signed-in
 * user (including one who has just logged in). The client IP comes from the same resolver as the rate limits
 * ({@code ClientIp}: in prod Cloudflare's {@code True-Client-IP}, which a client cannot forge). The country is
 * Cloudflare's {@code CF-IPCountry} header when present; nothing is looked up elsewhere.
 * <p>
 * Each visit (browser session) gets a random id in the {@link #VISIT_COOKIE} cookie, saved with every request it
 * makes, so the admin Journeys tab can follow one visitor from page to page. The cookie holds nothing else and ends
 * after {@link #VISIT_IDLE} without a request; it is only set on recorded requests, never on static files, which
 * a CDN may cache. Page changes inside the SPA never reach the server, so the app reports each one to
 * {@link PageViewController}, which stores the page in {@link #PAGE_VIEW_ATTRIBUTE}; the request is then recorded
 * as {@code VIEW <page>} instead of {@code POST /api/views}.
 * <p>
 * A visitor who opts out on the privacy page (the {@link #OPT_OUT_COOKIE} cookie), or whose browser sends Global
 * Privacy Control ({@code Sec-GPC: 1}), gets no visit: their requests are still recorded, as before visits existed,
 * but with no visit id (only the IP address could match them up), and any visit cookie they had is deleted.
 */
public class AccessLogFilter extends OncePerRequestFilter {

	public static final String REQUEST_ID_HEADER = "X-Request-Id";
	public static final String REQUEST_ID_MDC = "requestId";
	static final String COUNTRY_HEADER = "CF-IPCountry";
	public static final String VISIT_COOKIE = "visit";
	/** Set by the privacy page (so not HttpOnly) when the visitor asks not to be followed. */
	public static final String OPT_OUT_COOKIE = "no-visit";
	static final String GPC_HEADER = "Sec-GPC";
	/** A visit ends after this long without a request. */
	static final Duration VISIT_IDLE = Duration.ofMinutes(30);
	/**
	 * How long an opt-out lasts after the latest request. The server renews it, because Safari keeps a cookie set by a
	 * script for only 7 days.
	 */
	static final Duration OPT_OUT_AGE = Duration.ofDays(365);
	/** The page a page-view request reports (a String path), set by {@link PageViewController}. */
	static final String PAGE_VIEW_ATTRIBUTE = AccessLogFilter.class.getName() + ".pageView";
	static final String PAGE_VIEW_METHOD = "VIEW";

	/** Health checks, the polling of the Logs tab and Performance page, and the H2 console would drown out visits. */
	private static final List<String> SKIPPED_PREFIXES = List.of("/actuator", "/api/admin/logs", "/api/performance",
			"/h2-console");
	/** Bundles, images, favicon, robots.txt...: one page view loads many of them. */
	private static final Pattern STATIC_FILE = Pattern.compile(".*/[^/]+\\.[a-zA-Z0-9]{1,8}");
	private static final Pattern COUNTRY = Pattern.compile("[A-Z][A-Z0-9]");
	private static final Pattern TRACE_ID = Pattern.compile("[0-9a-f]{32}");
	/** What OpenTelemetry reports when there is no trace. */
	private static final String INVALID_TRACE_ID = "0".repeat(32);
	private static final Pattern VISIT_ID =
			Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

	private final AccessRecorder recorder;
	private final Function<HttpServletRequest, String> clientIp;
	private final Supplier<@Nullable String> traceId;
	private final Clock clock;

	/**
	 * @param traceId the current trace's id, if the request is being traced; it then becomes the request id, so the
	 *                request can be found in a tracing backend too
	 */
	public AccessLogFilter(AccessRecorder recorder, Function<HttpServletRequest, String> clientIp,
			Supplier<@Nullable String> traceId) {
		this(recorder, clientIp, traceId, Clock.systemUTC());
	}

	AccessLogFilter(AccessRecorder recorder, Function<HttpServletRequest, String> clientIp,
			Supplier<@Nullable String> traceId, Clock clock) {
		this.recorder = recorder;
		this.clientIp = clientIp;
		this.traceId = traceId;
		this.clock = clock;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String requestId = requestId();
		response.setHeader(REQUEST_ID_HEADER, requestId);
		MDC.put(REQUEST_ID_MDC, requestId);
		boolean tracked = isTracked(request.getRequestURI());
		// Before the chain, which may commit the response
		@Nullable String visit = tracked ? visit(request, response) : null;
		long start = clock.millis();
		// What the servlet container will answer if the chain throws
		int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
		try {
			chain.doFilter(request, response);
			status = response.getStatus();
		} finally {
			MDC.remove(REQUEST_ID_MDC);
			if (tracked) {
				int duration = (int) Math.min(Integer.MAX_VALUE, clock.millis() - start);
				OffsetDateTime at = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC)
						.truncatedTo(ChronoUnit.MICROS);
				recorder.record(new AccessLogEntry(at, requestId, describe(request, visit), status, duration));
			}
		}
	}

	/** The trace id (32 hex digits) when there is one, otherwise a random UUID (for example on health checks). */
	private String requestId() {
		String trace = traceId.get();
		return trace != null && TRACE_ID.matcher(trace).matches() && !trace.equals(INVALID_TRACE_ID)
				? trace
				: UUID.randomUUID().toString();
	}

	static boolean isTracked(String path) {
		return SKIPPED_PREFIXES.stream().noneMatch(path::startsWith) && !STATIC_FILE.matcher(path).matches();
	}

	/**
	 * The visit id from the request's cookie, or a new one. Either way the cookie is (re)sent, so the visit lasts
	 * until {@link #VISIT_IDLE} after its latest request. Null, and any visit cookie deleted, if the visitor opted
	 * out.
	 */
	private static @Nullable String visit(HttpServletRequest request, HttpServletResponse response) {
		String id = null;
		boolean hadCookie = false;
		boolean refused = false;
		boolean gpc = "1".equals(request.getHeader(GPC_HEADER));
		Cookie[] cookies = request.getCookies();
		if (cookies != null) {
			for (Cookie cookie : cookies) {
				if (cookie.getName().equals(VISIT_COOKIE)) {
					hadCookie = true;
					if (VISIT_ID.matcher(cookie.getValue()).matches()) {
						id = cookie.getValue();
					}
				} else if (cookie.getName().equals(OPT_OUT_COOKIE)) {
					refused = true;
				}
			}
		}
		if (refused) {
			response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(OPT_OUT_COOKIE, "1").path("/")
					.maxAge(OPT_OUT_AGE).secure(request.isSecure()).sameSite("Lax").build().toString());
		}
		if (refused || gpc) {
			if (hadCookie) {
				response.addHeader(HttpHeaders.SET_COOKIE, visitCookie(request, "", Duration.ZERO));
			}
			return null;
		}
		if (id == null) {
			id = UUID.randomUUID().toString();
		}
		response.addHeader(HttpHeaders.SET_COOKIE, visitCookie(request, id, VISIT_IDLE));
		return id;
	}

	private static String visitCookie(HttpServletRequest request, String value, Duration maxAge) {
		return ResponseCookie.from(VISIT_COOKIE, value).path("/").maxAge(maxAge).httpOnly(true)
				.secure(request.isSecure()).sameSite("Lax").build().toString();
	}

	private Request describe(HttpServletRequest request, @Nullable String visit) {
		String method = request.getMethod();
		String path = request.getRequestURI();
		@Nullable String referer = request.getHeader(HttpHeaders.REFERER);
		if (request.getAttribute(PAGE_VIEW_ATTRIBUTE) instanceof String page) {
			method = PAGE_VIEW_METHOD;
			path = page;
			// The page the app is already on, not where the visitor came from
			referer = null;
		}
		return new Request(clip(method, 10), clip(path, 500),
				clip(clientIp.apply(request), 45), country(request.getHeader(COUNTRY_HEADER)),
				clipOrNull(referer, 500),
				clipOrNull(request.getHeader(HttpHeaders.USER_AGENT), 500), username(), visit);
	}

	/** A two-letter country code, or null for none, unknown ({@code XX}) or anything malformed. */
	static @Nullable String country(@Nullable String header) {
		if (header == null) {
			return null;
		}
		String code = header.strip().toUpperCase(Locale.ROOT);
		return COUNTRY.matcher(code).matches() && !code.equals("XX") ? code : null;
	}

	private static @Nullable String username() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
			return null;
		}
		return clip(auth.getName(), 80);
	}

	private static String clip(String value, int max) {
		return value.length() > max ? value.substring(0, max) : value;
	}

	private static @Nullable String clipOrNull(@Nullable String value, int max) {
		return value == null || value.isBlank() ? null : clip(value, max);
	}
}
