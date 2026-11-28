package com.dylanmcneil.web.admin;

import com.dylanmcneil.web.message.MessageController.MessageView;
import com.dylanmcneil.web.message.MessageRepository;
import com.dylanmcneil.web.post.PostRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** The admin dashboard's API. Everything under /api/admin is admin only (see SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

	/** Most search results returned at once. */
	static final int SEARCH_LIMIT = 100;

	private final MessageRepository messages;
	private final PostRepository posts;

	public AdminController(MessageRepository messages, PostRepository posts) {
		this.messages = messages;
		this.posts = posts;
	}

	@GetMapping("/stats")
	public Stats stats() {
		OffsetDateTime weekAgo = OffsetDateTime.now(ZoneOffset.UTC).minusDays(7);
		return new Stats(messages.count(), messages.countByCreatedAtAfter(weekAgo),
				posts.countByPublishedAtIsNotNull(), posts.countByPublishedAtIsNull());
	}

	/** Messages whose author or body contains {@code q} (any case), newest first; all messages if it is blank. */
	@GetMapping("/messages")
	public List<MessageView> searchMessages(@RequestParam(defaultValue = "") String q) {
		Limit limit = Limit.of(SEARCH_LIMIT);
		var found = q.isBlank() ? messages.findByOrderByIdDesc(limit) : messages.search(q.strip(), limit);
		return found.stream().map(MessageView::of).toList();
	}

	/** Deletes several messages at once. Ids that do not exist are ignored. */
	@PostMapping("/messages/delete")
	@Transactional
	public Deleted deleteMessages(@Valid @RequestBody DeleteRequest request) {
		var found = messages.findAllById(request.ids());
		messages.deleteAll(found);
		return new Deleted(found.size());
	}

	public record Stats(long messages, long messagesLastWeek, long postsPublished, long postsDraft) {
	}

	public record DeleteRequest(@NotEmpty @Size(max = SEARCH_LIMIT) List<Long> ids) {
	}

	public record Deleted(int deleted) {
	}
}
