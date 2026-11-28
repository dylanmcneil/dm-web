package com.dylanmcneil.web.post;

import com.jayway.jsonpath.JsonPath;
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
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class PostTests {

	private static final RequestPostProcessor ADMIN = user("admin").roles("ADMIN");

	@Autowired
	WebApplicationContext context;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private static String json(String title, String body, boolean published) {
		return "{\"title\":\"" + title + "\",\"summary\":\"  \",\"body\":\"" + body + "\",\"published\":"
				+ published + "}";
	}

	private String create(String title, boolean published) throws Exception {
		return mvc.perform(post("/api/admin/posts").with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json(title, "# Hi\\n\\nBody", published)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
	}

	@Test
	void publishedPostsArePublicDraftsAreNot() throws Exception {
		String published = JsonPath.read(create("Public post", true), "$.slug");
		String draft = JsonPath.read(create("Secret draft", false), "$.slug");

		mvc.perform(get("/api/posts"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].slug", hasItem(published)))
				.andExpect(jsonPath("$[*].slug", not(hasItem(draft))))
				// The list leaves out bodies
				.andExpect(jsonPath("$[0].body").doesNotExist());

		mvc.perform(get("/api/posts/{slug}", published))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.title").value("Public post"))
				.andExpect(jsonPath("$.body").value("# Hi\n\nBody"))
				.andExpect(jsonPath("$.summary").value(nullValue()));
		mvc.perform(get("/api/posts/{slug}", draft)).andExpect(status().isNotFound());
		mvc.perform(get("/api/posts/{slug}", "no-such-post")).andExpect(status().isNotFound());

		// The admin can preview a draft
		mvc.perform(get("/api/posts/{slug}", draft).with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.published").value(false));
	}

	@Test
	void slugsComeFromTitlesAndStayUnique() throws Exception {
		String first = JsonPath.read(create("Hello, Wörld!", true), "$.slug");
		String second = JsonPath.read(create("Hello, Wörld!", true), "$.slug");
		assertThat(first).startsWith("hello-world");
		assertThat(second).isNotEqualTo(first).startsWith("hello-world-");
	}

	@Test
	void editingKeepsTheSlugAndFirstPublishTime() throws Exception {
		String created = create("Draft then publish", false);
		Number id = JsonPath.read(created, "$.id");
		String slug = JsonPath.read(created, "$.slug");

		String published = mvc.perform(put("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json("Renamed", "New body", true)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.slug").value(slug))
				.andExpect(jsonPath("$.title").value("Renamed"))
				.andExpect(jsonPath("$.publishedAt").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		String publishedAt = JsonPath.read(published, "$.publishedAt");

		mvc.perform(put("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json("Renamed again", "Body", true)))
				.andExpect(jsonPath("$.publishedAt").value(publishedAt));

		mvc.perform(put("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json("Unpublished", "Body", false)))
				.andExpect(jsonPath("$.published").value(false))
				.andExpect(jsonPath("$.publishedAt").value(nullValue()));

		mvc.perform(get("/api/admin/posts/{id}", id).with(ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.title").value("Unpublished"));
		mvc.perform(get("/api/admin/posts").with(ADMIN))
				.andExpect(jsonPath("$[*].slug", hasItem(slug)));
	}

	@Test
	void deletesPosts() throws Exception {
		Number id = JsonPath.read(create("Short lived", true), "$.id");
		mvc.perform(delete("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN))
				.andExpect(status().isNoContent());
		mvc.perform(delete("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN))
				.andExpect(status().isNotFound());
		mvc.perform(put("/api/admin/posts/{id}", id).with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json("Gone", "Body", true)))
				.andExpect(status().isNotFound());
	}

	@Test
	void rejectsInvalidPosts() throws Exception {
		mvc.perform(post("/api/admin/posts").with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json(" ", "Body", true)))
				.andExpect(status().isBadRequest());
		mvc.perform(post("/api/admin/posts").with(spaCsrf()).with(ADMIN)
						.contentType(MediaType.APPLICATION_JSON).content(json("t".repeat(201), "Body", true)))
				.andExpect(status().isBadRequest());
	}

	@Test
	void onlyTheAdminCanWritePosts() throws Exception {
		mvc.perform(get("/api/admin/posts")).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/admin/posts").with(spaCsrf())
						.contentType(MediaType.APPLICATION_JSON).content(json("Nope", "Body", true)))
				.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/admin/posts").with(spaCsrf()).with(user("someone").roles("USER"))
						.contentType(MediaType.APPLICATION_JSON).content(json("Nope", "Body", true)))
				.andExpect(status().isForbidden());
	}
}
