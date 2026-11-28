package com.dylanmcneil.web.market;

import com.dylanmcneil.web.market.MarketBook.Quote;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Browsers watching the market. Each gets a {@code trade} Server-Sent Event per trade read off Kafka.
 * <p>
 * Every stream holds an open connection, so there are at most {@link #MAX_PER_CLIENT} per client and
 * {@link #MAX_SUBSCRIBERS} in all; past either, {@link #subscribe} answers 503 and the page keeps its snapshot.
 * The {@code site.market.stream.subscribers} gauge counts the open streams, and {@code site.market.stream.rejected}
 * the ones refused.
 */
@Component
@ConditionalOnBooleanProperty("market.enabled")
public class MarketStream {

	/** What each {@code trade} event carries: the trade and its listing's quote after it. */
	public record TradeEvent(Trade trade, Quote quote) {
	}

	/** EventSource reconnects by itself, so a timeout just recycles idle or forgotten connections. */
	private static final Duration TIMEOUT = Duration.ofMinutes(15);

	static final int MAX_SUBSCRIBERS = 500;
	static final int MAX_PER_CLIENT = 4;

	/** Each open stream and the client it belongs to. */
	private final Map<SseEmitter, String> emitters = new ConcurrentHashMap<>();
	private final Map<String, Integer> perClient = new ConcurrentHashMap<>();
	private final Counter rejected;

	public MarketStream(MeterRegistry meters) {
		Gauge.builder("site.market.stream.subscribers", emitters, Map::size)
				.description("Browsers watching the market live").register(meters);
		this.rejected = Counter.builder("site.market.stream.rejected")
				.description("Market streams refused because too many were open").register(meters);
	}

	public SseEmitter subscribe(String client) {
		if (emitters.size() >= MAX_SUBSCRIBERS) {
			throw tooMany();
		}
		if (perClient.compute(client, (_, n) -> n == null ? 1 : n + 1) > MAX_PER_CLIENT) {
			release(client);
			throw tooMany();
		}
		SseEmitter emitter = new SseEmitter(TIMEOUT.toMillis());
		emitters.put(emitter, client);
		emitter.onCompletion(() -> drop(emitter));
		emitter.onTimeout(() -> drop(emitter));
		emitter.onError(_ -> drop(emitter));
		return emitter;
	}

	public void publish(Trade trade, Quote quote) {
		TradeEvent event = new TradeEvent(trade, quote);
		// The key set iterator is weakly consistent, so dropping as we go is safe
		for (SseEmitter emitter : emitters.keySet()) {
			try {
				emitter.send(SseEmitter.event().name("trade").data(event, MediaType.APPLICATION_JSON));
			} catch (IOException | IllegalStateException e) {
				// The browser went away
				drop(emitter);
			}
		}
	}

	int subscribers() {
		return emitters.size();
	}

	/** Several callbacks can fire for one stream; only the first one to remove it frees its client's slot. */
	private void drop(SseEmitter emitter) {
		String client = emitters.remove(emitter);
		if (client != null) {
			release(client);
		}
	}

	private void release(String client) {
		perClient.computeIfPresent(client, (_, n) -> n <= 1 ? null : n - 1);
	}

	private ResponseStatusException tooMany() {
		rejected.increment();
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Too many market streams open");
	}

	/** Lets graceful shutdown finish instead of waiting for open streams. */
	@PreDestroy
	void closeAll() {
		emitters.keySet().forEach(SseEmitter::complete);
		emitters.clear();
		perClient.clear();
	}
}
