package com.dylanmcneil.web.post;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;

/** The public blog. Drafts are only visible to the admin (who manages posts through {@link PostAdminController}). */
@RestController
@RequestMapping("/api/posts")
public class PostController {

	private final PostRepository repository;

	public PostController(PostRepository repository) {
		this.repository = repository;
	}

	/** Published posts, newest first. */
	@GetMapping
	public List<PostSummary> list() {
		return repository.findByPublishedAtIsNotNullOrderByPublishedAtDesc().stream().map(PostSummary::of).toList();
	}

	/** One post with its Markdown body. A draft is 404 except to the admin, who can preview it. */
	@GetMapping("/{slug}")
	public PostView get(@PathVariable String slug, HttpServletRequest request) {
		return repository.findBySlug(slug)
				.filter(p -> p.isPublished() || request.isUserInRole("ADMIN"))
				.map(PostView::of)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	public record PostSummary(Long id, String slug, String title, @Nullable String summary,
			@Nullable OffsetDateTime publishedAt) {
		static PostSummary of(Post p) {
			return new PostSummary(p.getId(), p.getSlug(), p.getTitle(), p.getSummary(), p.getPublishedAt());
		}
	}

	public record PostView(Long id, String slug, String title, @Nullable String summary, String body,
			boolean published, @Nullable OffsetDateTime publishedAt, OffsetDateTime updatedAt) {
		static PostView of(Post p) {
			return new PostView(p.getId(), p.getSlug(), p.getTitle(), p.getSummary(), p.getBody(), p.isPublished(),
					p.getPublishedAt(), p.getUpdatedAt());
		}
	}
}
