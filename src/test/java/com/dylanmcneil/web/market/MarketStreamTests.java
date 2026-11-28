package com.dylanmcneil.web.market;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarketStreamTests {

	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final MarketStream stream = new MarketStream(meters);

	@Test
	void limitsStreamsPerClient() {
		List<SseEmitter> open = new ArrayList<>();
		for (int i = 0; i < MarketStream.MAX_PER_CLIENT; i++) {
			open.add(stream.subscribe("a"));
		}
		assertThatThrownBy(() -> stream.subscribe("a"))
				.isInstanceOfSatisfying(ResponseStatusException.class,
						e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		stream.subscribe("b");
		assertThat(meters.get("site.market.stream.rejected").counter().count()).isEqualTo(1);
		assertThat(meters.get("site.market.stream.subscribers").gauge().value())
				.isEqualTo(MarketStream.MAX_PER_CLIENT + 1);

		// Closing one frees its slot (publish drops completed streams)
		open.getFirst().complete();
		MarketBook book = new MarketBook(MarketBookTests.props(5, 5));
		stream.publish(MarketBookTests.trade("GRNW", "28.00", 10), book.quote("GRNW"));
		stream.subscribe("a");
	}

	@Test
	void limitsStreamsInTotal() {
		for (int i = 0; i < MarketStream.MAX_SUBSCRIBERS; i++) {
			stream.subscribe("client-" + i);
		}
		assertThatThrownBy(() -> stream.subscribe("someone-new")).isInstanceOf(ResponseStatusException.class);
		assertThat(stream.subscribers()).isEqualTo(MarketStream.MAX_SUBSCRIBERS);
	}
}
