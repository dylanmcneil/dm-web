package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Snapshot;
import com.dylanmcneil.web.security.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Public, read-only view of the virtual market. Absent (404) when {@code market.enabled} is off. */
@RestController
@ConditionalOnBooleanProperty("market.enabled")
public class MarketController {

	private final MarketBook book;
	private final MarketStream stream;
	private final ClientIp clientIp;

	public MarketController(MarketBook book, MarketStream stream, ClientIp clientIp) {
		this.book = book;
		this.stream = stream;
		this.clientIp = clientIp;
	}

	/** Every quote with its recent prices, and the latest trades (newest first). */
	@GetMapping("/api/market")
	public Snapshot snapshot() {
		return book.snapshot();
	}

	/** Live {@code trade} events, one per trade read off Kafka. 503 if too many streams are open. */
	@GetMapping(path = "/api/market/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter stream(HttpServletRequest request) {
		return stream.subscribe(clientIp.of(request));
	}
}
