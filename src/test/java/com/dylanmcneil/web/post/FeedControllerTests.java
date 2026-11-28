package com.dylanmcneil.web.post;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "site.base-url=https://example.test/")
class FeedControllerTests {

	@Autowired
	WebApplicationContext context;

	@Autowired
	PostRepository posts;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
	}

	private Post save(String slug, String title, String summary, boolean published) {
		return posts.save(new Post(slug, title, summary, "Body", published));
	}

	@Test
	void robotsPointsAtTheSitemapAndHidesAdmin() throws Exception {
		mvc.perform(get("/robots.txt"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
				.andExpect(content().string(containsString("Disallow: /admin")))
				.andExpect(content().string(containsString("Sitemap: https://example.test/sitemap.xml")))
				.andExpect(content().string(not(containsString("Disallow: /api"))))
				.andExpect(header().string("Cache-Control", "max-age=3600, public"));
	}

	@Test
	void sitemapListsPagesAndPublishedPostsOnly() throws Exception {
		save("feed-sitemap-live", "Live", null, true);
		save("feed-sitemap-draft", "Draft", null, false);

		String xml = mvc.perform(get("/sitemap.xml"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_XML))
				.andReturn().getResponse().getContentAsString();

		assertWellFormed(xml);
		assertThat(xml)
				.contains("<loc>https://example.test/</loc>")
				.contains("<loc>https://example.test/blog</loc>")
				.contains("<loc>https://example.test/guestbook</loc>")
				.contains("<loc>https://example.test/market</loc>")
				.contains("<loc>https://example.test/changelog</loc>")
				.contains("<loc>https://example.test/performance</loc>")
				.contains("<loc>https://example.test/blog/feed-sitemap-live</loc><lastmod>")
				.doesNotContain("feed-sitemap-draft");
	}

	@Test
	void feedIsValidRssWithEscapedPublishedPosts() throws Exception {
		save("feed-rss-live", "Tips & <tricks>", "Quotes \"here\" & 'there'", true);
		save("feed-rss-draft", "Unpublished", null, false);

		String xml = mvc.perform(get("/feed.xml"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(FeedController.RSS))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		assertWellFormed(xml);
		assertThat(xml)
				.contains("<title>Tips &amp; &lt;tricks&gt;</title>")
				.contains("<link>https://example.test/blog/feed-rss-live</link>")
				.contains("<description>Quotes &quot;here&quot; &amp; &apos;there&apos;</description>")
				.contains("<pubDate>")
				.contains("<lastBuildDate>")
				.doesNotContain("feed-rss-draft");
	}

	@Test
	void feedStaysWellFormedWhenAPostHasControlCharacters() throws Exception {
		// Text pasted from a word processor can carry characters XML 1.0 forbids, such as a form feed
		save("feed-rss-control", "Page\fbreak", "Bell\u0007 and\u0000 null", true);

		String xml = mvc.perform(get("/feed.xml"))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		assertWellFormed(xml);
		assertThat(xml)
				.contains("<title>Pagebreak</title>")
				.contains("<description>Bell and null</description>");
	}

	@Test
	void escapeDropsCharactersXmlForbidsButKeepsTabsNewlinesAndEmoji() {
		assertThat(FeedController.escape("a\u0001b\tc\nd\re￾f 😀")).isEqualTo("ab\tc\nd\ref 😀");
		// A lone surrogate is not a character at all
		assertThat(FeedController.escape("x\uD83Dy")).isEqualTo("xy");
	}

	@Test
	void escapeHandlesEveryReservedCharacter() {
		assertThat(FeedController.escape("a&b<c>d\"e'f é")).isEqualTo("a&amp;b&lt;c&gt;d&quot;e&apos;f é");
	}

	private static void assertWellFormed(String xml) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		assertThat(factory.newDocumentBuilder()
				.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
				.getDocumentElement())
				.isNotNull();
	}
}
