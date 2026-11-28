package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsControllerTests {

	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final MetricsController controller = new MetricsController(meters);

	private void request(String metric, String method, String uri, String outcome, long millis, String... tags) {
		Timer.builder(metric).tags("method", method, "uri", uri, "outcome", outcome).tags(tags).register(meters)
				.record(Duration.ofMillis(millis));
	}

	@Test
	void mergesStatusCodesIntoOneRowPerEndpointBusiestFirst() {
		request("http.server.requests", "GET", "/api/posts", "SUCCESS", 10, "status", "200");
		request("http.server.requests", "GET", "/api/posts", "SUCCESS", 30, "status", "200");
		request("http.server.requests", "GET", "/api/posts", "SERVER_ERROR", 50, "status", "500");
		request("http.server.requests", "GET", "/api/posts/{slug}", "CLIENT_ERROR", 5, "status", "404");
		request("http.client.requests", "GET", "/users/{user}/repos", "SUCCESS", 200, "client.name", "api.github.com");

		var snapshot = controller.metrics();

		assertThat(snapshot.server().endpoints()).extracting(MetricsController.Endpoint::name)
				.containsExactly("GET /api/posts", "GET /api/posts/{slug}");
		var posts = snapshot.server().endpoints().getFirst();
		assertThat(posts.count()).isEqualTo(3);
		assertThat(posts.serverErrors()).isEqualTo(1);
		assertThat(posts.clientErrors()).isZero();
		assertThat(posts.meanMs()).isEqualTo(30);
		assertThat(posts.maxMs()).isEqualTo(50);
		assertThat(snapshot.server().endpoints().get(1).clientErrors()).isEqualTo(1);
		assertThat(snapshot.server().requests()).isEqualTo(4);
		assertThat(snapshot.server().serverErrors()).isEqualTo(1);
		assertThat(snapshot.server().clientErrors()).isEqualTo(1);
		assertThat(snapshot.client().endpoints()).extracting(MetricsController.Endpoint::name)
				.containsExactly("GET api.github.com/users/{user}/repos");
	}

	@Test
	void listsOnlyTheBusiestEndpoints() {
		for (int i = 0; i < MetricsController.TOP_ENDPOINTS + 3; i++) {
			request("http.server.requests", "GET", "/p" + i, "SUCCESS", 1);
		}
		var server = controller.metrics().server();
		assertThat(server.endpoints()).hasSize(MetricsController.TOP_ENDPOINTS);
		assertThat(server.requests()).isEqualTo(MetricsController.TOP_ENDPOINTS + 3);
	}

	@Test
	void marketAndDatabaseAreLeftOutWhenTheyAreOff() {
		var snapshot = controller.metrics();
		assertThat(snapshot.market()).isNull();
		assertThat(snapshot.database()).isNull();
		assertThat(snapshot.uptimeSeconds()).isNull();
	}

	@Test
	void uptimeIsInSecondsWhateverTheRegistrysTimeUnit() {
		// The OTLP registry's base time unit is milliseconds, unlike the in-memory one's
		MeterRegistry millis = new SimpleMeterRegistry(SimpleConfig.DEFAULT, Clock.SYSTEM) {
			@Override
			protected TimeUnit getBaseTimeUnit() {
				return TimeUnit.MILLISECONDS;
			}
		};
		TimeGauge.builder("process.uptime", () -> 90_000, TimeUnit.MILLISECONDS).register(millis);
		assertThat(new MetricsController(millis).metrics().uptimeSeconds()).isEqualTo(90.0);
	}

	@Test
	void summarisesTheMarket() {
		AtomicInteger subscribers = new AtomicInteger(3);
		Gauge.builder("site.market.stream.subscribers", subscribers, AtomicInteger::get).register(meters);
		Gauge.builder("site.market.last_trade.age", () -> Double.NaN).register(meters);
		Counter.builder("site.market.trades.published").tag("result", "ok").register(meters).increment(5);
		Counter.builder("site.market.trades.consumed").tag("outcome", "applied").register(meters).increment(4);
		Counter.builder("site.market.stream.rejected").register(meters).increment();

		var market = controller.metrics().market();

		assertThat(market).isNotNull();
		assertThat(market.subscribers()).isEqualTo(3);
		assertThat(market.published()).containsEntry("ok", 5.0);
		assertThat(market.consumed()).containsEntry("applied", 4.0);
		assertThat(market.rejectedStreams()).isEqualTo(1);
		// No trade yet: NaN, which JSON cannot carry, becomes null
		assertThat(market.lastTradeAgeSeconds()).isNull();
	}
}
