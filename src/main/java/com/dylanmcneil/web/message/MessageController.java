package com.dylanmcneil.web.message;

import com.dylanmcneil.web.DbText;
import com.dylanmcneil.web.security.ClientIp;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/messages")
public class MessageController {

	/** Messages per page. The SPA shows "Load more" while it gets full pages. */
	static final int PAGE_SIZE = 20;

	/** Guestbook posts, tagged {@code outcome}: saved, rate_limited or honeypot (a bot, answered but not kept). */
	static final String METRIC = "site.guestbook.posts";

	private final MessageRepository repository;
	private final MessagePostLimiter limiter;
	private final ClientIp clientIp;
	private final Counter saved;
	private final Counter rateLimited;
	private final Counter honeypot;

	public MessageController(MessageRepository repository, MessagePostLimiter limiter, ClientIp clientIp,
			MeterRegistry meters) {
		this.repository = repository;
		this.limiter = limiter;
		this.clientIp = clientIp;
		this.saved = counter(meters, "saved");
		this.rateLimited = counter(meters, "rate_limited");
		this.honeypot = counter(meters, "honeypot");
	}

	private static Counter counter(MeterRegistry meters, String outcome) {
		return Counter.builder(METRIC).description("Guestbook posts").tag("outcome", outcome).register(meters);
	}

	/** Newest first. Pass the id of the last message you have as {@code before} for the next page. */
	@GetMapping
	public List<MessageView> list(@RequestParam(required = false) @Nullable Long before) {
		List<Message> page = before == null
				? repository.findByOrderByIdDesc(Limit.of(PAGE_SIZE))
				: repository.findByIdLessThanOrderByIdDesc(before, Limit.of(PAGE_SIZE));
		return page.stream().map(MessageView::of).toList();
	}

	@PostMapping
	public ResponseEntity<MessageView> create(@Valid @RequestBody NewMessage request, HttpServletRequest http) {
		String client = clientIp.of(http);
		Duration wait = limiter.retryAfter(client);
		if (!wait.isZero()) {
			rateLimited.increment();
			// Round up so clients never retry a second too early
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.header(HttpHeaders.RETRY_AFTER, String.valueOf(wait.toSeconds() + 1))
					.build();
		}
		limiter.record(client);

		Message message = new Message(DbText.of(request.author()).strip(), DbText.of(request.body()).strip());
		if (message.getAuthor().isEmpty() || message.getBody().isEmpty()) {
			// Nothing left once NUL characters are dropped (@NotBlank does not count them as blank)
			return ResponseEntity.badRequest().build();
		}
		if (request.website() != null && !request.website().isBlank()) {
			// Honeypot: people never see the "website" field, so only bots fill it in. Answer as if it
			// worked, so the bot has no reason to adapt, but keep nothing.
			honeypot.increment();
			return ResponseEntity.status(HttpStatus.CREATED).body(MessageView.of(message));
		}
		MessageView view = MessageView.of(repository.save(message));
		saved.increment();
		return ResponseEntity.status(HttpStatus.CREATED).body(view);
	}

	/** Admin only (see SecurityConfig). */
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable long id) {
		if (!repository.existsById(id)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		repository.deleteById(id);
	}

	/** {@code website} is the honeypot: a field hidden from people, so it is only ever filled in by bots. */
	public record NewMessage(
			@NotBlank @Size(max = 80) String author,
			@NotBlank @Size(max = 500) String body,
			@Nullable String website) {
	}

	public record MessageView(@Nullable Long id, String author, String body, OffsetDateTime createdAt) {
		public static MessageView of(Message m) {
			return new MessageView(m.getId(), m.getAuthor(), m.getBody(), m.getCreatedAt());
		}
	}
}
