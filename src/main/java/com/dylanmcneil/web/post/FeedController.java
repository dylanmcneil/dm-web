package com.dylanmcneil.web.post;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * What search engines and feed readers ask for: {@code /robots.txt}, {@code /sitemap.xml} and an RSS feed of the
 * blog at {@code /feed.xml}. Links are absolute, built on {@code site.base-url}.
 */
@RestController
public class FeedController {

	static final MediaType RSS = MediaType.parseMediaType("application/rss+xml;charset=UTF-8");

	/** Pages that are always there. Posts are added from the database. */
	private static final List<String> PAGES = List.of("/", "/blog", "/guestbook", "/market", "/changelog",
			"/performance", "/privacy");

	/** Long enough to spare the database, short enough that a new post shows up soon. */
	private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofHours(1)).cachePublic();

	private final PostRepository posts;
	private final String baseUrl;
	private final String siteName;

	public FeedController(PostRepository posts, @Value("${site.base-url:https://dylanmcneil.com}") String baseUrl,
			@Value("${site.name:Dylan McNeil}") String siteName) {
		this.posts = posts;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		this.siteName = siteName;
	}

	/** Admin pages are kept out of search results. The API stays crawlable: Google needs it to render the blog. */
	@GetMapping(path = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
	public ResponseEntity<String> robots() {
		String body = """
				User-agent: *
				Disallow: /admin
				Disallow: /login

				Sitemap: %s/sitemap.xml
				""".formatted(baseUrl);
		return ResponseEntity.ok().cacheControl(CACHE).body(body);
	}

	@GetMapping(path = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
	public ResponseEntity<String> sitemap() {
		StringBuilder xml = new StringBuilder("""
				<?xml version="1.0" encoding="UTF-8"?>
				<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
				""");
		PAGES.forEach(path -> xml.append("  <url><loc>").append(escape(baseUrl + path)).append("</loc></url>\n"));
		for (Post post : posts.findByPublishedAtIsNotNullOrderByPublishedAtDesc()) {
			xml.append("  <url><loc>").append(escape(postUrl(post))).append("</loc><lastmod>")
					.append(post.getUpdatedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate())
					.append("</lastmod></url>\n");
		}
		xml.append("</urlset>\n");
		return ResponseEntity.ok().cacheControl(CACHE).body(xml.toString());
	}

	/** RSS 2.0, newest post first. Readers get the summary and follow the link for the full post. */
	@GetMapping(path = "/feed.xml")
	public ResponseEntity<String> feed() {
		List<Post> published = posts.findByPublishedAtIsNotNullOrderByPublishedAtDesc();
		StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
				.append("<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\">\n<channel>\n")
				.append("  <title>").append(escape(siteName)).append("</title>\n")
				.append("  <link>").append(escape(baseUrl + "/blog")).append("</link>\n")
				.append("  <description>").append(escape("Posts from " + siteName)).append("</description>\n")
				.append("  <language>en</language>\n")
				.append("  <atom:link href=\"").append(escape(baseUrl + "/feed.xml"))
				.append("\" rel=\"self\" type=\"application/rss+xml\"/>\n");
		if (!published.isEmpty()) {
			xml.append("  <lastBuildDate>").append(rfc1123(publishedAt(published.getFirst())))
					.append("</lastBuildDate>\n");
		}
		for (Post post : published) {
			String link = escape(postUrl(post));
			xml.append("  <item>\n")
					.append("    <title>").append(escape(post.getTitle())).append("</title>\n")
					.append("    <link>").append(link).append("</link>\n")
					.append("    <guid isPermaLink=\"true\">").append(link).append("</guid>\n")
					.append("    <pubDate>").append(rfc1123(publishedAt(post))).append("</pubDate>\n");
			if (post.getSummary() != null) {
				xml.append("    <description>").append(escape(post.getSummary())).append("</description>\n");
			}
			xml.append("  </item>\n");
		}
		xml.append("</channel>\n</rss>\n");
		return ResponseEntity.ok().contentType(RSS).cacheControl(CACHE).body(xml.toString());
	}

	private String postUrl(Post post) {
		return baseUrl + "/blog/" + post.getSlug();
	}

	/** Only published posts are listed, so this is never null in practice. */
	private static OffsetDateTime publishedAt(Post post) {
		return Objects.requireNonNull(post.getPublishedAt());
	}

	private static String rfc1123(OffsetDateTime time) {
		return DateTimeFormatter.RFC_1123_DATE_TIME.format(time.withOffsetSameInstant(ZoneOffset.UTC));
	}

	/**
	 * Escapes the five characters XML reserves (never with a named entity XML does not define), and drops those
	 * XML 1.0 does not allow at all, such as control characters pasted in with a post: one would make the whole
	 * feed unreadable.
	 */
	static String escape(String text) {
		StringBuilder out = new StringBuilder(text.length());
		text.codePoints().forEach(c -> {
			switch (c) {
				case '&' -> out.append("&amp;");
				case '<' -> out.append("&lt;");
				case '>' -> out.append("&gt;");
				case '"' -> out.append("&quot;");
				case '\'' -> out.append("&apos;");
				default -> {
					if (isXmlChar(c)) {
						out.appendCodePoint(c);
					}
				}
			}
		});
		return out.toString();
	}

	/** XML 1.0's Char production. A lone surrogate is not one. */
	private static boolean isXmlChar(int c) {
		return c == '\t' || c == '\n' || c == '\r'
				|| (c >= 0x20 && c <= 0xD7FF)
				|| (c >= 0xE000 && c <= 0xFFFD)
				|| (c >= 0x10000 && c <= 0x10FFFF);
	}
}
