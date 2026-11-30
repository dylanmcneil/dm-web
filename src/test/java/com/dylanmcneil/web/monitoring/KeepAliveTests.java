package com.dylanmcneil.web.monitoring;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class KeepAliveTests {

	private final List<String> requests = new CopyOnWriteArrayList<>();
	private HttpServer server;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
			boolean liveness = exchange.getRequestURI().getPath().equals("/actuator/health/liveness");
			exchange.sendResponseHeaders(liveness ? 200 : 404, -1);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private String baseUrl() {
		return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
	}

	@Test
	void pingsTheSitesOwnHealthCheck() {
		KeepAlive keepAlive = new KeepAlive(baseUrl() + "/");

		keepAlive.ping();

		assertThat(keepAlive.target().toString()).isEqualTo(baseUrl() + "/actuator/health/liveness");
		assertThat(requests).containsExactly("GET /actuator/health/liveness");
	}

	@Test
	void aFailedPingIsOnlyLogged() {
		KeepAlive keepAlive = new KeepAlive(baseUrl());
		server.stop(0);

		assertThatCode(keepAlive::ping).doesNotThrowAnyException();
	}
}
