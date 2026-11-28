package com.dylanmcneil.web;

import org.springframework.boot.SpringApplication;

/**
 * Runs the site locally with the virtual market on, against an in-process Kafka broker, so you need neither
 * Docker nor a real broker: {@code ./gradlew bootTestRun}. The broker and its trades go away when you stop it.
 */
public final class TestWebApplication {

	private TestWebApplication() {
	}

	public static void main(String[] args) {
		SpringApplication.from(WebApplication::main).run("--market.enabled=true", "--market.embedded-broker=true");
	}
}
