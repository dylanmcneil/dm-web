package com.dylanmcneil.web.monitoring;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class MonitoringTests {

	private static final Logger LOG = LoggerFactory.getLogger(MonitoringTests.class);
	private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private static RequestPostProcessor from(String ip) {
		return request -> {
			request.setRemoteAddr(ip);
			return request;
		};
	}

	@Test
	void logsTabShowsRecentLinesFilteredByLevel() throws Exception {
		String marker = "marker-" + UUID.randomUUID();
		LOG.info("{} info", marker);
		LOG.warn("{} warn", marker, new IllegalStateException("boom"));

		mvc.perform(get("/api/admin/logs").param("level", "WARN").param("limit", "2000").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].message", hasItem(marker + " warn")))
				.andExpect(jsonPath("$[*].message", not(hasItem(marker + " info"))))
				.andExpect(jsonPath("$[?(@.message == '" + marker + " warn')].stackTrace",
						hasItem(org.hamcrest.Matchers.containsString("IllegalStateException: boom"))))
				.andExpect(jsonPath("$[?(@.message == '" + marker + " warn')].logger", hasItem("MonitoringTests")));
	}

	@Test
	void logsAfterAnIdOnlyReturnsNewerLines() throws Exception {
		LogBuffer buffer = context.getBean(LogBuffer.class);
		LOG.info("before");
		long last = buffer.since(0, ch.qos.logback.classic.Level.TRACE, 1).getFirst().id();
		LOG.info("after {}", last);

		mvc.perform(get("/api/admin/logs").param("after", String.valueOf(last)).with(ADMIN))
				.andExpect(jsonPath("$[*].message", hasItem("after " + last)))
				.andExpect(jsonPath("$[*].message", not(hasItem("before"))));
	}

	@Test
	void logLinesCarryTheRequestId() throws Exception {
		MvcResult result = mvc.perform(get("/api/admin/stats").with(user("someone").roles("USER")))
				.andExpect(status().isForbidden())
				.andExpect(header().exists(AccessLogFilter.REQUEST_ID_HEADER))
				.andReturn();
		String requestId = result.getResponse().getHeader(AccessLogFilter.REQUEST_ID_HEADER);
		assertThat(requestId).hasSize(36);
		assertThat(org.slf4j.MDC.get(AccessLogFilter.REQUEST_ID_MDC)).isNull();
	}

	@Test
	void recordsWhoVisitedAndWhereFrom() throws Exception {
		String ip = "203.0.113.10";
		mvc.perform(get("/api/posts").with(from(ip))
						.header(AccessLogFilter.COUNTRY_HEADER, "gb")
						.header(HttpHeaders.REFERER, "https://news.example/item?id=1")
						.header(HttpHeaders.USER_AGENT, "TestBrowser/1.0"))
				.andExpect(status().isOk());
		mvc.perform(get("/blog/no-such-post").with(from(ip))).andExpect(status().isNotFound());

		mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$[0].path").value("/blog/no-such-post"))
				.andExpect(jsonPath("$[1].path").value("/api/posts"))
				.andExpect(jsonPath("$[1].method").value("GET"))
				.andExpect(jsonPath("$[1].status").value(200))
				.andExpect(jsonPath("$[1].country").value("GB"))
				.andExpect(jsonPath("$[1].referer").value("https://news.example/item?id=1"))
				.andExpect(jsonPath("$[1].userAgent").value("TestBrowser/1.0"))
				.andExpect(jsonPath("$[1].username").value(nullValue()))
				.andExpect(jsonPath("$[1].requestId").isString());

		mvc.perform(get("/api/admin/requests").param("ip", ip).param("path", "BLOG").with(ADMIN))
				.andExpect(jsonPath("$.length()").value(1));
		// Plain text, not a LIKE pattern: "_" and "%" match only themselves
		mvc.perform(get("/api/admin/requests").param("ip", ip).param("path", "/blog_no").with(ADMIN))
				.andExpect(jsonPath("$.length()").value(0));
		mvc.perform(get("/api/admin/requests").param("ip", ip).param("path", "%").with(ADMIN))
				.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void listsRequestsWithoutFilters() throws Exception {
		// What the Visitors tab asks for when it opens: no ip, no path, no page
		String ip = "203.0.113.12";
		mvc.perform(get("/api/posts").with(from(ip))).andExpect(status().isOk());

		mvc.perform(get("/api/admin/requests").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].ip", hasItem(ip)));
		mvc.perform(get("/api/admin/requests").param("ip", " ").param("path", "").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].ip", hasItem(ip)));
	}

	@Test
	void recordsTheSignedInUserAndStatus() throws Exception {
		String ip = "203.0.113.11";
		mvc.perform(get("/api/admin/stats").with(ADMIN).with(from(ip))).andExpect(status().isOk());
		mvc.perform(get("/api/admin/stats").with(from(ip))).andExpect(status().isUnauthorized());

		mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(jsonPath("$[0].status").value(401))
				.andExpect(jsonPath("$[0].username").value(nullValue()))
				.andExpect(jsonPath("$[1].status").value(200))
				.andExpect(jsonPath("$[1].username").value("admin"));
	}

	@Test
	void skipsStaticFilesHealthChecksAndLogPolling() throws Exception {
		String ip = "203.0.113.12";
		mvc.perform(get("/favicon.ico").with(from(ip)));
		mvc.perform(get("/actuator/health").with(from(ip)));
		mvc.perform(get("/api/admin/logs").with(ADMIN).with(from(ip)));

		mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void pagesRequestsWithBefore() throws Exception {
		String ip = "203.0.113.13";
		for (int i = 0; i < VisitorController.PAGE + 1; i++) {
			mvc.perform(get("/api/posts").with(from(ip)));
		}
		MvcResult first = mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(jsonPath("$.length()").value(VisitorController.PAGE))
				.andReturn();
		String body = first.getResponse().getContentAsString();
		long lastId = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$[99].id")).longValue();

		mvc.perform(get("/api/admin/requests").param("ip", ip).param("before", String.valueOf(lastId)).with(ADMIN))
				.andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void summarisesVisitors() throws Exception {
		String ip = "203.0.113.14";
		for (int i = 0; i < 3; i++) {
			mvc.perform(get("/api/posts").with(from(ip)).header(AccessLogFilter.COUNTRY_HEADER, "IE")
					.header(HttpHeaders.REFERER, "https://search.example/"));
		}

		mvc.perform(get("/api/admin/visitors").param("days", "500").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.days").value(VisitorController.MAX_DAYS))
				.andExpect(jsonPath("$.requests").isNumber())
				.andExpect(jsonPath("$.visitors").isNumber())
				.andExpect(jsonPath("$.topVisitors[?(@.ip == '" + ip + "')].requests", hasItem(3)))
				.andExpect(jsonPath("$.topVisitors[?(@.ip == '" + ip + "')].country", hasItem("IE")))
				.andExpect(jsonPath("$.topPaths[*].key", hasItem("/api/posts")))
				.andExpect(jsonPath("$.topReferers[*].key", hasItem("https://search.example/")))
				.andExpect(jsonPath("$.topCountries[*].key", hasItem("IE")));
	}

	/** Sends the visit cookie, keeping any others (so it goes after {@code spaCsrf()}, which replaces them). */
	private static RequestPostProcessor visit(String id) {
		return request -> {
			Cookie[] others = request.getCookies() == null ? new Cookie[0] : request.getCookies();
			Cookie[] cookies = java.util.Arrays.copyOf(others, others.length + 1);
			cookies[others.length] = new Cookie(AccessLogFilter.VISIT_COOKIE, id);
			request.setCookies(cookies);
			return request;
		};
	}

	@Test
	void givesEachVisitACookieThatLastsWhileItIsActive() throws Exception {
		MvcResult first = mvc.perform(get("/api/posts")).andExpect(status().isOk()).andReturn();
		Cookie cookie = first.getResponse().getCookie(AccessLogFilter.VISIT_COOKIE);
		assertThat(cookie).isNotNull();
		assertThat(cookie.getValue()).matches("[0-9a-f-]{36}");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getMaxAge()).isEqualTo((int) AccessLogFilter.VISIT_IDLE.toSeconds());
		assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");

		// Kept, and renewed, while the visit goes on
		mvc.perform(get("/api/posts").cookie(cookie))
				.andExpect(cookie().value(AccessLogFilter.VISIT_COOKIE, cookie.getValue()));
		// A malformed one is replaced
		mvc.perform(get("/api/posts").with(visit("not-a-visit")))
				.andExpect(cookie().value(AccessLogFilter.VISIT_COOKIE, not(cookie.getValue())))
				.andExpect(cookie().value(AccessLogFilter.VISIT_COOKIE, not("not-a-visit")));
		// Never on static files, which a CDN may cache, or health checks
		mvc.perform(get("/favicon.ico")).andExpect(cookie().doesNotExist(AccessLogFilter.VISIT_COOKIE));
		mvc.perform(get("/actuator/health")).andExpect(cookie().doesNotExist(AccessLogFilter.VISIT_COOKIE));
	}

	@Test
	void followsOneVisitThroughTheSite() throws Exception {
		String id = UUID.randomUUID().toString();
		String ip = "203.0.113.20";
		mvc.perform(get("/blog").with(visit(id)).with(from(ip))
				.header(HttpHeaders.REFERER, "https://search.example/"));
		mvc.perform(get("/api/posts").with(visit(id)).with(from(ip)));
		mvc.perform(post(PageViewController.PATH).with(spaCsrf()).with(visit(id)).with(from(ip))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"path\": \"/guestbook?page=2#sign\"}")
						.header(HttpHeaders.REFERER, "https://dylanmcneil.com/guestbook"))
				.andExpect(status().isNoContent());
		mvc.perform(get("/api/posts").with(visit(UUID.randomUUID().toString())).with(from(ip)));

		mvc.perform(get("/api/admin/journeys/" + id).with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[0].path").value("/blog"))
				.andExpect(jsonPath("$[0].referer").value("https://search.example/"))
				.andExpect(jsonPath("$[1].path").value("/api/posts"))
				.andExpect(jsonPath("$[2].method").value("VIEW"))
				.andExpect(jsonPath("$[2].path").value("/guestbook"))
				.andExpect(jsonPath("$[2].referer").value(nullValue()))
				.andExpect(jsonPath("$[2].visit").value(id));

		mvc.perform(get("/api/admin/journeys").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.visit == '" + id + "')].requests", hasItem(3)))
				.andExpect(jsonPath("$[?(@.visit == '" + id + "')].pages", hasItem(2)))
				.andExpect(jsonPath("$[?(@.visit == '" + id + "')].ip", hasItem(ip)));
		mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(jsonPath("$[1].visit").value(id));
	}

	@Test
	void followsNoOneWhoOptedOut() throws Exception {
		String ip = "203.0.113.21";
		String id = UUID.randomUUID().toString();
		// Opted out on the privacy page: the visit they had is deleted
		mvc.perform(get("/api/posts").with(from(ip)).with(visit(id))
						.cookie(new Cookie(AccessLogFilter.OPT_OUT_COOKIE, "1")))
				.andExpect(cookie().maxAge(AccessLogFilter.VISIT_COOKIE, 0))
				// Renewed, and still readable by the privacy page
				.andExpect(cookie().maxAge(AccessLogFilter.OPT_OUT_COOKIE, 365 * 24 * 60 * 60))
				.andExpect(cookie().httpOnly(AccessLogFilter.OPT_OUT_COOKIE, false));
		mvc.perform(get("/api/posts").with(from(ip)).cookie(new Cookie(AccessLogFilter.OPT_OUT_COOKIE, "1")))
				.andExpect(cookie().doesNotExist(AccessLogFilter.VISIT_COOKIE));
		// Global Privacy Control
		mvc.perform(get("/api/posts").with(from(ip)).header(AccessLogFilter.GPC_HEADER, "1"))
				.andExpect(cookie().doesNotExist(AccessLogFilter.VISIT_COOKIE));

		// Still counted, but not followed
		mvc.perform(get("/api/admin/requests").param("ip", ip).with(ADMIN))
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$[*].visit", everyItem(nullValue())));
		mvc.perform(get("/api/admin/journeys/" + id).with(ADMIN)).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void leavesOutVisitsOfOneRequest() throws Exception {
		String id = UUID.randomUUID().toString();
		mvc.perform(get("/").with(visit(id)));

		mvc.perform(get("/api/admin/journeys").with(ADMIN))
				.andExpect(jsonPath("$[*].visit", not(hasItem(id))));
	}

	@Test
	void refusesPageViewsOfOtherSites() throws Exception {
		String tooLong = "/" + "a".repeat(500);
		for (String path : new String[] {"https://elsewhere.example/", "//elsewhere.example/", "", tooLong}) {
			mvc.perform(post(PageViewController.PATH).with(spaCsrf()).contentType(MediaType.APPLICATION_JSON)
							.content("{\"path\": \"" + path + "\"}"))
					.andExpect(status().isBadRequest());
		}
		// Other sites cannot post views for a visitor
		mvc.perform(post(PageViewController.PATH).contentType(MediaType.APPLICATION_JSON).content("{\"path\": \"/\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void adminOnly() throws Exception {
		mvc.perform(get("/api/admin/logs")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/visitors")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/requests").with(user("someone").roles("USER"))).andExpect(status().isForbidden());
		mvc.perform(get("/api/admin/journeys")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/journeys/x").with(user("someone").roles("USER"))).andExpect(status().isForbidden());
	}
}
