package com.dylanmcneil.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the SPA fallback in {@link SpaWebConfig}. Uses the stub index.html from src/test/resources/static.
 */
@SpringBootTest
class SpaRoutingTests {

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	@Test
	void servesExistingStaticFile() throws Exception {
		mvc.perform(get("/index.html"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("spa-test-index")));
	}

	@Test
	void clientSideRouteFallsBackToIndex() throws Exception {
		mvc.perform(get("/about/team"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("spa-test-index")));
	}

	@Test
	void missingAssetIs404() throws Exception {
		mvc.perform(get("/missing-bundle.js")).andExpect(status().isNotFound());
	}

	@Test
	void unknownActuatorPathIs404() throws Exception {
		mvc.perform(get("/actuator/nope")).andExpect(status().isNotFound());
	}

	@Test
	void loginRouteIsServedBySpaNotSpringSecurity() throws Exception {
		mvc.perform(get("/login"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("spa-test-index")));
	}

	@Test
	void unknownApiPathIs404() throws Exception {
		// Anonymous callers are stopped by the API's default-deny before routing
		mvc.perform(get("/api/nope/deeper")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/nope/deeper").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
	}

	@Test
	void staticFilesRevalidateInsteadOfNoStore() throws Exception {
		mvc.perform(get("/index.html"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-cache"));
		mvc.perform(get("/guestbook"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-cache"));
	}

	@Test
	void hashedBundlesAreCachedForAYear() throws Exception {
		mvc.perform(get("/main-TEST1234.js"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
	}

	@Test
	void sendsThePrecompressedCopyTheBrowserAccepts() throws Exception {
		mvc.perform(get("/main-TEST1234.js").header("Accept-Encoding", "gzip, deflate, br"))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Encoding", "br"))
				.andExpect(header().string("Vary", containsString("Accept-Encoding")))
				.andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
				.andExpect(content().contentTypeCompatibleWith("text/javascript"))
				.andExpect(content().string(containsString("brotli stub")));
		mvc.perform(get("/main-TEST1234.js").header("Accept-Encoding", "gzip"))
				.andExpect(header().string("Content-Encoding", "gzip"))
				.andExpect(content().string(containsString("gzip stub")));
		mvc.perform(get("/main-TEST1234.js"))
				.andExpect(header().doesNotExist("Content-Encoding"))
				.andExpect(content().string(not(containsString("stub"))));
	}

	@Test
	void missingHashedBundleIs404NotIndex() throws Exception {
		// An old tab asking for a chunk from the previous release must not get index.html back as JavaScript
		mvc.perform(get("/chunk-GONE0000.js")).andExpect(status().isNotFound());
	}

	@Test
	void everyResponseCarriesSecurityHeaders() throws Exception {
		for (String path : new String[] {"/", "/api/auth/me"}) {
			mvc.perform(get(path))
					.andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
					.andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
					.andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
					.andExpect(header().string("Permissions-Policy", containsString("camera=()")))
					.andExpect(header().string("Cross-Origin-Opener-Policy", "same-origin"))
					.andExpect(header().string("Cross-Origin-Embedder-Policy", "credentialless"))
					.andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"));
		}
	}
}
