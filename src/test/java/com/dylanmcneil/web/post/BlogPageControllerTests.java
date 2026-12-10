package com.dylanmcneil.web.post;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Blog post pages carry the post's own link preview tags. Uses the stub index.html from src/test/resources. */
@SpringBootTest(properties = "site.base-url=https://example.test/")
class BlogPageControllerTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	PostRepository posts;

	@Autowired
	BlogPageController controller;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private String page(String path, int status) throws Exception {
		return mvc.perform(get(path))
				.andExpect(status().is(status))
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
				.andExpect(header().string("Cache-Control", "no-cache"))
				.andReturn().getResponse().getContentAsString();
	}

	@Test
	void publishedPostGetsItsOwnTitleDescriptionAndPreviewTags() throws Exception {
		posts.save(new Post("og-live", "Tips & <tricks>", "Quotes \"here\"", "Body", true));

		String html = page("/blog/og-live", 200);

		assertThat(html)
				.contains("spa-test-index")
				.contains("<title>Tips &amp; &lt;tricks&gt; · Dylan McNeil</title>")
				.contains("<meta name=\"description\" content=\"Quotes &quot;here&quot;\" />")
				.contains("<link rel=\"canonical\" href=\"https://example.test/blog/og-live\" />")
				.contains("<meta property=\"og:type\" content=\"article\" />")
				.contains("<meta property=\"og:title\" content=\"Tips &amp; &lt;tricks&gt;\" />")
				.contains("<meta property=\"og:description\" content=\"Quotes &quot;here&quot;\" />")
				.contains("<meta property=\"og:url\" content=\"https://example.test/blog/og-live\" />")
				.contains("<meta property=\"article:published_time\" content=\"")
				.contains("<meta name=\"twitter:card\" content=\"summary\" />")
				// The site-wide tags are replaced, not duplicated
				.doesNotContain("Site description")
				.doesNotContain("<title>Dylan McNeil</title>")
				.doesNotContain("<meta property=\"og:title\" content=\"Dylan McNeil\" />");
		assertThat(html.indexOf("og:title")).isLessThan(html.indexOf("</head>"));
	}

	@Test
	void draftIsAnswered404LikeAMissingPostSoItsSlugCannotBeFoundByGuessing() throws Exception {
		posts.save(new Post("og-draft", "Secret draft", "Not yet", "Body", false));

		String draft = page("/blog/og-draft", 404);

		assertThat(draft).contains("spa-test-index").contains("Site description").doesNotContain("Secret draft")
				.isEqualTo(page("/blog/og-no-such-post", 404));
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	void draftIsTheUnchangedAppForTheAdminToPreview() throws Exception {
		posts.save(new Post("og-draft-admin", "Admin draft", null, "Body", false));

		assertThat(page("/blog/og-draft-admin", 200)).contains("spa-test-index").doesNotContain("Admin draft");
	}

	@Test
	@WithMockUser(roles = "ADMIN")
	void missingPostIs404ForTheAdminToo() throws Exception {
		assertThat(page("/blog/og-no-such-post-admin", 404)).contains("spa-test-index");
	}

	@Test
	void missingPostIs404ButStillTheApp() throws Exception {
		assertThat(page("/blog/og-no-such-post", 404)).contains("spa-test-index").contains("Site description");
	}

	@Test
	void blogIndexIsStillTheApp() throws Exception {
		mvc.perform(get("/blog")).andExpect(status().isOk())
				.andExpect(content().string(containsString("spa-test-index")));
	}

	@Test
	void descriptionFallsBackToThePlainTextStartOfTheBody() {
		Post post = new Post("og-body", "Title", null,
				"# Heading\n\nSome **bold** text with [a link](https://example.com) and `code`. " + "word ".repeat(60),
				true);

		String description = BlogPageController.description(post);

		assertThat(description).startsWith("Heading Some bold text with a link and code. word")
				.endsWith("…")
				.doesNotContain("https://")
				.hasSizeLessThanOrEqualTo(BlogPageController.DESCRIPTION_LENGTH);
	}

	@Test
	void blankSummaryFallsBackToTheBody() {
		assertThat(BlogPageController.description(new Post("og-blank", "T", "  ", "Just the body", true)))
				.isEqualTo("Just the body");
	}

	@Test
	void pageWithoutAHeadIsLeftAlone() {
		Post post = new Post("og-nohead", "T", null, "B", true);

		assertThat(controller.withTags("<html><body>x</body></html>", post)).isEqualTo("<html><body>x</body></html>");
	}
}
