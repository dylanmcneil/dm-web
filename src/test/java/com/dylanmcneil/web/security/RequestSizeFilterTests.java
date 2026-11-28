package com.dylanmcneil.web.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RequestSizeFilterTests {

	private final RequestSizeFilter filter = new RequestSizeFilter();

	private MockHttpServletResponse send(MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request, response, chain);
		if (chain.getRequest() != null) {
			response.setStatus(200);
		}
		return response;
	}

	private static MockHttpServletRequest post(int bytes) {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/messages");
		request.setContent(new byte[bytes]);
		return request;
	}

	@Test
	void letsBodiesUpToTheLimitThrough() throws Exception {
		assertThat(send(post((int) RequestSizeFilter.MAX_BODY_BYTES)).getStatus()).isEqualTo(200);
		assertThat(send(new MockHttpServletRequest("GET", "/")).getStatus()).isEqualTo(200);
	}

	@Test
	void refusesLargerBodies() throws Exception {
		assertThat(send(post((int) RequestSizeFilter.MAX_BODY_BYTES + 1)).getStatus()).isEqualTo(413);
	}

	@Test
	void refusesChunkedBodies() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/messages");
		request.addHeader("Transfer-Encoding", "chunked");
		assertThat(send(request).getStatus()).isEqualTo(411);
	}
}
