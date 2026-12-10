package com.dylanmcneil.web.post;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Serves a blog post's page ({@code /blog/<slug>}) as the SPA's index.html with the post's title, description and
 * Open Graph / Twitter card tags in {@code <head>}. Link previews (Slack, LinkedIn, X, Discord, iMessage) and most
 * crawlers read the HTML without running JavaScript, so tags the Angular app sets in the browser never reach them,
 * and every shared post would otherwise preview as the home page.
 * <p>
 * Only published posts get their own tags. A draft's page is index.html unchanged, so nothing about the draft is in
 * it, and its status is 404 to everyone but the admin, as for a slug with no post. A visitor therefore cannot tell
 * a draft from a missing post by guessing its slug (slugs come from titles), just as {@code GET /api/posts/{slug}}
 * answers 404 for a draft. The app renders the page either way: the admin's preview, or its "That post doesn't
 * exist" page.
 */
@Controller
public class BlogPageController {

	/** Longest description, in characters: about what previews and search results show before cutting it off. */
	static final int DESCRIPTION_LENGTH = 160;

	/** The tags index.html may already carry that this replaces: title, description, Open Graph and Twitter. */
	private static final Pattern HEAD_TAGS = Pattern.compile(
			"\\s*(?:<title>[^<]*</title>|<meta\\s[^>]*?(?:name=\"description\"|property=\"og:[^\"]*\""
					+ "|name=\"twitter:[^\"]*\")[^>]*>|<link\\s[^>]*?rel=\"canonical\"[^>]*>)",
			Pattern.CASE_INSENSITIVE);

	private static final Pattern MARKDOWN_LINK = Pattern.compile("!?\\[([^\\]]*)\\]\\([^)]*\\)");
	private static final Pattern MARKDOWN_SYNTAX = Pattern.compile("[#*_`>~|]+");
	private static final Pattern WHITESPACE = Pattern.compile("\\s+");

	private final PostRepository posts;
	private final String baseUrl;
	private final String siteName;
	private volatile @Nullable String index;

	public BlogPageController(PostRepository posts,
			@Value("${site.base-url:https://dylanmcneil.com}") String baseUrl,
			@Value("${site.name:Dylan McNeil}") String siteName) {
		this.posts = posts;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
		this.siteName = siteName;
	}

	@GetMapping(path = "/blog/{slug}", produces = MediaType.TEXT_HTML_VALUE)
	public ResponseEntity<String> post(@PathVariable String slug, HttpServletRequest request) {
		String page = index();
		Optional<Post> post = posts.findBySlug(slug);
		boolean visible = post.filter(p -> p.isPublished() || request.isUserInRole("ADMIN")).isPresent();
		ResponseEntity.BodyBuilder response = ResponseEntity
				.status(visible ? HttpStatus.OK : HttpStatus.NOT_FOUND)
				.contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
				// As index.html itself (SpaWebConfig): revalidate, so an edited post's tags show at once
				.cacheControl(CacheControl.noCache());
		return response.body(post.filter(Post::isPublished).map(p -> withTags(page, p)).orElse(page));
	}

	/** {@code page} with its title, description, Open Graph and Twitter tags replaced by the post's. */
	String withTags(String page, Post post) {
		String title = FeedController.escape(post.getTitle() + " · " + siteName);
		String description = FeedController.escape(description(post));
		String url = FeedController.escape(baseUrl + "/blog/" + post.getSlug());
		StringBuilder tags = new StringBuilder()
				.append("\n    <title>").append(title).append("</title>")
				.append("\n    <meta name=\"description\" content=\"").append(description).append("\" />")
				.append("\n    <link rel=\"canonical\" href=\"").append(url).append("\" />")
				.append("\n    <meta property=\"og:type\" content=\"article\" />")
				.append("\n    <meta property=\"og:site_name\" content=\"").append(FeedController.escape(siteName))
				.append("\" />")
				.append("\n    <meta property=\"og:title\" content=\"").append(FeedController.escape(post.getTitle()))
				.append("\" />")
				.append("\n    <meta property=\"og:description\" content=\"").append(description).append("\" />")
				.append("\n    <meta property=\"og:url\" content=\"").append(url).append("\" />");
		OffsetDateTime publishedAt = post.getPublishedAt();
		if (publishedAt != null) {
			tags.append("\n    <meta property=\"article:published_time\" content=\"")
					.append(DateTimeFormatter.ISO_OFFSET_DATE_TIME
							.format(publishedAt.withOffsetSameInstant(ZoneOffset.UTC)))
					.append("\" />");
		}
		tags.append("\n    <meta name=\"twitter:card\" content=\"summary\" />\n  ");

		String stripped = HEAD_TAGS.matcher(page).replaceAll("");
		int head = stripped.toLowerCase(Locale.ROOT).indexOf("</head>");
		if (head < 0) {
			return stripped;
		}
		return stripped.substring(0, head) + tags + stripped.substring(head);
	}

	/** The post's summary, or else the start of its body as plain text, cut at a word to fit previews. */
	static String description(Post post) {
		String summary = post.getSummary();
		String text = summary != null && !summary.isBlank() ? summary : post.getBody();
		text = MARKDOWN_LINK.matcher(text).replaceAll("$1");
		text = MARKDOWN_SYNTAX.matcher(text).replaceAll("");
		text = WHITESPACE.matcher(text).replaceAll(" ").strip();
		if (text.length() <= DESCRIPTION_LENGTH) {
			return text;
		}
		int cut = text.lastIndexOf(' ', DESCRIPTION_LENGTH - 1);
		return text.substring(0, cut > 0 ? cut : DESCRIPTION_LENGTH - 1).stripTrailing() + "…";
	}

	/** index.html from the bundled Angular build, read once. */
	private String index() {
		String page = index;
		if (page == null) {
			try {
				page = new ClassPathResource("/static/index.html").getContentAsString(StandardCharsets.UTF_8);
			} catch (IOException e) {
				throw new UncheckedIOException("No static/index.html: is the frontend bundled?", e);
			}
			index = page;
		}
		return page;
	}
}
