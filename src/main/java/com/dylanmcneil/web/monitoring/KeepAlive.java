package com.dylanmcneil.web.monitoring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Keeps Render's free plan from putting the app to sleep, which it does after 15 minutes without a request from
 * outside. Every few minutes the app calls its own health check at its public address, so the request comes in
 * through Render like a visitor's would. The health check is left out of the access log and the request metrics, so
 * this adds nothing to the Visitors or Metrics tabs. It calls the liveness probe, which does not touch the database,
 * so the database can still sleep while nobody visits.
 * <p>
 * Awake all the time, one free service uses about 744 of the 750 free instance hours Render gives an account each
 * month. Off unless {@code site.keep-alive.enabled} is set (KEEP_ALIVE=true in render.yaml).
 */
@Component
@ConditionalOnProperty("site.keep-alive.enabled")
public class KeepAlive {

	private static final Logger LOG = LoggerFactory.getLogger(KeepAlive.class);
	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private final URI health;
	/** A plain client, not Spring's instrumented one, so the pings stay off the Metrics tab's calls. */
	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(TIMEOUT)
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	public KeepAlive(@Value("${site.base-url}") String baseUrl) {
		this.health = URI.create(baseUrl.replaceAll("/+$", "") + "/actuator/health/liveness");
	}

	@Scheduled(initialDelayString = "1m", fixedDelayString = "${site.keep-alive.interval:10m}")
	public void ping() {
		HttpRequest request = HttpRequest.newBuilder(health).timeout(TIMEOUT).GET().build();
		try {
			int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
			if (status != 200) {
				LOG.warn("Keep-alive ping to {} answered {}", health, status);
			}
		} catch (IOException e) {
			LOG.warn("Keep-alive ping to {} failed: {}", health, e.toString());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	URI target() {
		return health;
	}
}
