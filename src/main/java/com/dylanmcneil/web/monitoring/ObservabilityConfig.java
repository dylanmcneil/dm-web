package com.dylanmcneil.web.monitoring;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

import java.util.List;

/**
 * Metrics and traces. Spring Boot does most of it: every request, outgoing HTTP call (GitHub), JVM, Hikari pool,
 * Kafka client and Logback event is measured, and every request is traced. The site's own meters are created where
 * the events happen (the market, the guestbook, logins, the access log) and the admin Metrics tab reads them all
 * through {@link MetricsController}. Exporting them is configured in application.properties.
 */
@Configuration(proxyBeanMethods = false)
class ObservabilityConfig {

	/**
	 * Requests left out of metrics and traces: Render's health checks every few seconds, the Performance page's
	 * polling, and the market's Server-Sent Events streams, which stay open for up to 15 minutes and would swamp the
	 * latency figures (the {@code site.market.stream.subscribers} gauge counts them instead).
	 */
	static final List<String> UNOBSERVED_PATHS = List.of("/actuator", "/api/market/stream", "/api/performance");

	@Bean
	ObservationPredicate skipUnobservedRequests() {
		return (_, context) -> !(context instanceof ServerRequestObservationContext request)
				|| UNOBSERVED_PATHS.stream().noneMatch(request.getCarrier().getRequestURI()::startsWith);
	}
}
