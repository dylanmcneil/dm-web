package com.dylanmcneil.web;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * HTTP settings for server-side GitHub API calls (projects list, changelog). Visitors wait on those services while
 * they refresh their cache under a lock, so without a timeout one hung connection would stall that page for everyone.
 */
public final class GitHubHttp {

	public static final Duration TIMEOUT = Duration.ofSeconds(5);

	private GitHubHttp() {
	}

	/**
	 * A client for the API at {@code apiUrl} with {@link #requestFactory()}. Its calls are measured and traced
	 * ({@code http.client.requests}), so slow or failing GitHub calls show on the admin Metrics tab.
	 */
	public static RestClient.Builder builder(String apiUrl, ObservationRegistry observations) {
		return builder(apiUrl, TIMEOUT, observations);
	}

	/** As {@link #builder(String, ObservationRegistry)}, with a longer read timeout for slower endpoints. */
	public static RestClient.Builder builder(String apiUrl, Duration readTimeout, ObservationRegistry observations) {
		return RestClient.builder().baseUrl(apiUrl).requestFactory(requestFactory(readTimeout))
				.observationRegistry(observations);
	}

	/** Connect and read both time out after {@link #TIMEOUT}. */
	public static JdkClientHttpRequestFactory requestFactory() {
		return requestFactory(TIMEOUT);
	}

	/** Connect times out after {@link #TIMEOUT}, read after {@code readTimeout}, for slower endpoints. */
	public static JdkClientHttpRequestFactory requestFactory(Duration readTimeout) {
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
		factory.setReadTimeout(readTimeout);
		return factory;
	}
}
