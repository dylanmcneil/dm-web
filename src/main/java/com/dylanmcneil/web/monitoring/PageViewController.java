package com.dylanmcneil.web.monitoring;

import com.dylanmcneil.web.DbText;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The SPA reports each page it navigates to, because those page changes never reach the server. Nothing is saved
 * here: {@link AccessLogFilter} records this request as a {@code VIEW} of the page, with the visitor's visit, IP and
 * so on. Open to everyone (CSRF still applies, so other sites cannot post views).
 */
@RestController
public class PageViewController {

	public static final String PATH = "/api/views";

	@PostMapping(PATH)
	public ResponseEntity<Void> view(@RequestBody PageView view, HttpServletRequest request) {
		String page = page(view.path());
		if (page == null) {
			return ResponseEntity.badRequest().build();
		}
		request.setAttribute(AccessLogFilter.PAGE_VIEW_ATTRIBUTE, page);
		return ResponseEntity.noContent().build();
	}

	/** The path of a page on this site, without its query or fragment; null if it is not one. */
	static @Nullable String page(@Nullable String url) {
		if (url == null) {
			return null;
		}
		String path = DbText.of(url.strip());
		int end = indexOfAny(path, '?', '#');
		path = end < 0 ? path : path.substring(0, end);
		// "//host/..." would be another site
		if (!path.startsWith("/") || path.startsWith("//") || path.length() > 500) {
			return null;
		}
		return path;
	}

	private static int indexOfAny(String text, char a, char b) {
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == a || c == b) {
				return i;
			}
		}
		return -1;
	}

	public record PageView(@Nullable String path) {
	}
}
