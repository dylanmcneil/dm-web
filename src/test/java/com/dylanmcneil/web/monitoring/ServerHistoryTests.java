package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ServerHistoryTests {

	private static final Instant START = Instant.parse("2026-11-27T12:00:00Z");

	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final AtomicInteger threads = new AtomicInteger(40);
	private Instant now = START;
	private final Clock clock = new Clock() {
		@Override
		public ZoneOffset getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	};

	/** Keeps three samples. */
	private final ServerHistory history = new ServerHistory(meters, clock, Duration.ofMinutes(1),
			Duration.ofMinutes(3));

	ServerHistoryTests() {
		Gauge.builder("jvm.threads.live", threads, AtomicInteger::get).register(meters);
	}

	private void sampleAt(int minute, int liveThreads) {
		now = START.plus(Duration.ofMinutes(minute));
		threads.set(liveThreads);
		history.sample();
	}

	@Test
	void keepsTheLatestSamplesInTheWindow() {
		for (int minute = 0; minute < 5; minute++) {
			sampleAt(minute, 40 + minute);
		}

		assertThat(history.since(null)).extracting(s -> s.jvm().threads()).containsExactly(42.0, 43.0, 44.0);
		assertThat(history.since(null).getFirst().at()).isEqualTo(START.plus(Duration.ofMinutes(2)));
	}

	@Test
	void givesOnlyTheSamplesAfterSince() {
		sampleAt(0, 40);
		sampleAt(1, 41);
		sampleAt(2, 42);

		assertThat(history.since(START.plus(Duration.ofMinutes(1)))).extracting(s -> s.jvm().threads())
				.containsExactly(42.0);
		assertThat(history.since(START.plus(Duration.ofMinutes(2)))).isEmpty();
	}

	@Test
	void readsTheFiguresNowWithoutRecordingThem() {
		sampleAt(0, 40);
		now = START.plusSeconds(20);
		threads.set(47);

		var current = history.now();

		assertThat(current.at()).isEqualTo(START.plusSeconds(20));
		assertThat(current.jvm().threads()).isEqualTo(47.0);
		assertThat(history.since(null)).hasSize(1);
		assertThat(history.startedAt()).isEqualTo(START);
	}
}
