package com.dylanmcneil.web.admin;

import com.dylanmcneil.web.message.Message;
import com.dylanmcneil.web.message.MessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static com.dylanmcneil.web.SpaCsrf.spaCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class AdminControllerTests {

	private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

	@Autowired
	WebApplicationContext context;

	@Autowired
	MessageRepository messages;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	@Test
	void statsCountMessagesAndPosts() throws Exception {
		messages.save(new Message("Stats", "counted"));
		mvc.perform(get("/api/admin/stats").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.messages", greaterThanOrEqualTo(1)))
				.andExpect(jsonPath("$.messagesLastWeek", greaterThanOrEqualTo(1)))
				.andExpect(jsonPath("$.postsPublished").isNumber())
				.andExpect(jsonPath("$.postsDraft").isNumber());
	}

	@Test
	void searchesAuthorAndBodyIgnoringCase() throws Exception {
		messages.save(new Message("Needle Author", "plain"));
		messages.save(new Message("Plain", "has a NEEDLE inside"));
		messages.save(new Message("Plain", "nothing here"));

		mvc.perform(get("/api/admin/messages").param("q", "needle").with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$[0].body").value("has a NEEDLE inside"))
				.andExpect(jsonPath("$[1].author").value("Needle Author"));

		mvc.perform(get("/api/admin/messages").with(ADMIN))
				.andExpect(jsonPath("$[*].body", hasItem("nothing here")));
	}

	@Test
	void bulkDeletesAndIgnoresUnknownIds() throws Exception {
		long a = messages.save(new Message("Bulk", "one")).getId();
		long b = messages.save(new Message("Bulk", "two")).getId();
		long keep = messages.save(new Message("Bulk", "keep")).getId();

		mvc.perform(post("/api/admin/messages/delete").with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[" + a + "," + b + ",999999]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.deleted").value(2));

		assertThat(messages.existsById(a)).isFalse();
		assertThat(messages.existsById(b)).isFalse();
		assertThat(messages.existsById(keep)).isTrue();
	}

	@Test
	void bulkDeleteNeedsIds() throws Exception {
		mvc.perform(post("/api/admin/messages/delete").with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void adminOnly() throws Exception {
		mvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/messages").with(user("someone").roles("USER")))
				.andExpect(status().isForbidden());
		mvc.perform(post("/api/admin/messages/delete").with(spaCsrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void searchTreatsLikeWildcardsAsPlainText() throws Exception {
		messages.save(new Message("Wild", "zz-wild 100% sure"));
		messages.save(new Message("Wild", "zz-wild 100 percent"));
		messages.save(new Message("Wild", "zz-wild snake_case"));
		messages.save(new Message("Wild", "zz-wild snakeXcase"));

		mvc.perform(get("/api/admin/messages").param("q", "zz-wild 100%").with(ADMIN))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].body").value("zz-wild 100% sure"));
		mvc.perform(get("/api/admin/messages").param("q", "snake_case").with(ADMIN))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].body").value("zz-wild snake_case"));
	}

	@Test
	void searchResultsAreNewestFirst() throws Exception {
		messages.save(new Message("Order", "zz-order older"));
		messages.save(new Message("Order", "zz-order newer"));
		mvc.perform(get("/api/admin/messages").param("q", "zz-order").with(ADMIN))
				.andExpect(jsonPath("$[0].body").value("zz-order newer"))
				.andExpect(jsonPath("$[*].author", everyItem(is("Order"))));
	}
}
