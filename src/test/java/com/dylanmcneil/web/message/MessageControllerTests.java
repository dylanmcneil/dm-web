package com.dylanmcneil.web.message;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.concurrent.atomic.AtomicInteger;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class MessageControllerTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	MessageRepository repository;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	/**
	 * A guestbook POST carrying CSRF the way the SPA does, from a fresh client address each time so tests do not
	 * trip the per-client post limit (which has its own test).
	 */
	private static MockHttpServletRequestBuilder postMessage(String content) {
		return postMessageFrom("198.51.100." + CLIENTS.incrementAndGet(), content);
	}

	private static MockHttpServletRequestBuilder postMessageFrom(String client, String content) {
		return post("/api/messages").with(spaCsrf()).with(request -> {
			request.setRemoteAddr(client);
			return request;
		}).contentType(MediaType.APPLICATION_JSON).content(content);
	}

	private static final AtomicInteger CLIENTS = new AtomicInteger();

	private static String json(String author, String body) {
		return "{\"author\":\"" + author + "\",\"body\":\"" + body + "\"}";
	}

	@Test
	void stripsSurroundingWhitespace() throws Exception {
		mvc.perform(postMessage(json("  Ada  ", "  Hi  ")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.author").value("Ada"))
				.andExpect(jsonPath("$.body").value("Hi"))
				.andExpect(jsonPath("$.createdAt").isNotEmpty());
	}

	@Test
	void dropsNulCharactersPostgresCannotStore() throws Exception {
		mvc.perform(postMessage(json("A\\u0000da", "Hi\\u0000 there")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.author").value("Ada"))
				.andExpect(jsonPath("$.body").value("Hi there"));
	}

	@Test
	void rejectsMessageThatIsOnlyNulCharacters() throws Exception {
		mvc.perform(postMessage(json("Ada", "\\u0000\\u0000"))).andExpect(status().isBadRequest());
	}

	@Test
	void newestMessageIsListedFirst() throws Exception {
		mvc.perform(postMessage(json("Order", "latest")))
				.andExpect(status().isCreated());
		mvc.perform(get("/api/messages"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].body").value("latest"));
	}

	@Test
	void rejectsAuthorOver80Chars() throws Exception {
		mvc.perform(postMessage(json("a".repeat(81), "ok")))
				.andExpect(status().isBadRequest());
	}

	@Test
	void rejectsBodyOver500Chars() throws Exception {
		mvc.perform(postMessage(json("ok", "b".repeat(501))))
				.andExpect(status().isBadRequest());
	}

	@Test
	void rejectsMalformedJson() throws Exception {
		mvc.perform(postMessage("{not json"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void pagesWithBefore() throws Exception {
		for (int i = 0; i < MessageController.PAGE_SIZE + 1; i++) {
			mvc.perform(postMessage(json("Pager", "page " + i))).andExpect(status().isCreated());
		}
		String first = mvc.perform(get("/api/messages"))
				.andExpect(jsonPath("$.length()").value(MessageController.PAGE_SIZE))
				.andExpect(jsonPath("$[0].body").value("page " + MessageController.PAGE_SIZE))
				.andReturn().getResponse().getContentAsString();
		Number last = JsonPath.read(first, "$[" + (MessageController.PAGE_SIZE - 1) + "].id");

		mvc.perform(get("/api/messages").param("before", last.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].body").value("page 0"))
				.andExpect(jsonPath("$[0].id").value(last.longValue() - 1));
	}

	@Test
	void honeypotPostsAreAcceptedButNotStored() throws Exception {
		long before = repository.count();
		mvc.perform(postMessage("{\"author\":\"Bot\",\"body\":\"spam\",\"website\":\"http://spam.example\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.author").value("Bot"))
				.andExpect(jsonPath("$.id").doesNotExist());
		assertThat(repository.count()).isEqualTo(before);
	}

	@Test
	void blankHoneypotIsAPerson() throws Exception {
		mvc.perform(postMessage("{\"author\":\"Ada\",\"body\":\"hi\",\"website\":\"\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber());
	}

	@Test
	void throttlesFloodsFromOneClient() throws Exception {
		String flooder = "203.0.113.99";
		for (int i = 0; i < MessagePostLimiter.MAX_POSTS; i++) {
			mvc.perform(postMessageFrom(flooder, json("Flood", "msg " + i))).andExpect(status().isCreated());
		}
		mvc.perform(postMessageFrom(flooder, json("Flood", "one too many")))
				.andExpect(status().isTooManyRequests())
				.andExpect(header().exists("Retry-After"));
		mvc.perform(postMessage(json("Someone else", "still fine"))).andExpect(status().isCreated());
	}
}
