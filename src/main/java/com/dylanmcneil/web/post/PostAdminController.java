package com.dylanmcneil.web.post;

import com.dylanmcneil.web.post.PostController.PostView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Writing posts. Everything under /api/admin is admin only (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin/posts")
public class PostAdminController {

	private final PostRepository repository;

	public PostAdminController(PostRepository repository) {
		this.repository = repository;
	}

	/** Every post, drafts included: drafts first, then newest. */
	@GetMapping
	public List<PostView> list() {
		return repository.findAllByOrderByPublishedAtDescIdDesc().stream().map(PostView::of).toList();
	}

	@GetMapping("/{id}")
	public PostView get(@PathVariable long id) {
		return PostView.of(find(id));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public PostView create(@Valid @RequestBody PostRequest request) {
		String slug = Slugs.unique(request.title(), repository::existsBySlug);
		Post post = new Post(slug, request.title().strip(), blankToNull(request.summary()), request.body(),
				request.published());
		return PostView.of(repository.save(post));
	}

	@PutMapping("/{id}")
	@Transactional
	public PostView update(@PathVariable long id, @Valid @RequestBody PostRequest request) {
		Post post = find(id);
		post.edit(request.title().strip(), blankToNull(request.summary()), request.body(), request.published(),
				OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
		return PostView.of(post);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Transactional
	public void delete(@PathVariable long id) {
		repository.delete(find(id));
	}

	private Post find(long id) {
		return repository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	private static @Nullable String blankToNull(@Nullable String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	public record PostRequest(
			@NotBlank @Size(max = 200) String title,
			@Nullable @Size(max = 300) String summary,
			@NotBlank @Size(max = 50_000) String body,
			boolean published) {
	}
}
