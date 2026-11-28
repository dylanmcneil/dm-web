package com.dylanmcneil.web.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpTests {

	private static MockHttpServletRequest request() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("10.0.0.1");
		// What a client could send to pose as someone else; never trusted directly
		request.addHeader("X-Forwarded-For", "198.51.100.9");
		return request;
	}

	@Test
	void usesTheRemoteAddressWhenNoHeaderIsConfigured() {
		assertThat(new ClientIp("").of(request())).isEqualTo("10.0.0.1");
	}

	@Test
	void usesTheConfiguredHeader() {
		MockHttpServletRequest request = request();
		request.addHeader("True-Client-IP", " 203.0.113.7 ");
		assertThat(new ClientIp("True-Client-IP").of(request)).isEqualTo("203.0.113.7");
	}

	@Test
	void fallsBackToTheRemoteAddressWhenTheHeaderIsMissingOrBlank() {
		ClientIp clientIp = new ClientIp("True-Client-IP");
		assertThat(clientIp.of(request())).isEqualTo("10.0.0.1");

		MockHttpServletRequest blank = request();
		blank.addHeader("True-Client-IP", " ");
		assertThat(clientIp.of(blank)).isEqualTo("10.0.0.1");
	}
}
