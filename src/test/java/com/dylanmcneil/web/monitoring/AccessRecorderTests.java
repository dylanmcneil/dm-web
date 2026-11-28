package com.dylanmcneil.web.monitoring;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.dylanmcneil.web.monitoring.AccessLogEntry.Request;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccessRecorderTests {

	private static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");
	private final AccessLogRepository repository = mock(AccessLogRepository.class);
	private final MeterRegistry meters = new SimpleMeterRegistry();
	private final AccessRecorder recorder = new AccessRecorder(repository, Duration.ofDays(30),
			Clock.fixed(NOW, ZoneOffset.UTC), meters);

	private static AccessLogEntry entry() {
		return new AccessLogEntry(OffsetDateTime.now(ZoneOffset.UTC), "id", new Request("GET", "/", "127.0.0.1",
				null, null, null, null, null), 200, 1);
	}

	@Test
	@SuppressWarnings("unchecked")
	void flushSavesWhatWasQueuedOnce() {
		assertThat(recorder.record(entry())).isTrue();
		assertThat(recorder.record(entry())).isTrue();
		recorder.flush();
		recorder.flush();

		ArgumentCaptor<List<AccessLogEntry>> saved = ArgumentCaptor.forClass(List.class);
		verify(repository).saveAll(saved.capture());
		assertThat(saved.getValue()).hasSize(2);
	}

	@Test
	void dropsEntriesWhenTheQueueIsFull() {
		for (int i = 0; i < AccessRecorder.QUEUE_CAPACITY; i++) {
			recorder.record(entry());
		}
		assertThat(meters.get("site.access_log.queued").gauge().value()).isEqualTo(AccessRecorder.QUEUE_CAPACITY);
		assertThat(recorder.record(entry())).isFalse();
		assertThat(meters.get("site.access_log.dropped").counter().count()).isEqualTo(1);
	}

	@Test
	void aFailedSaveIsLoggedNotThrown() {
		when(repository.saveAll(anyList())).thenThrow(new IllegalStateException("db down"));
		recorder.record(entry());
		recorder.record(entry());
		recorder.flush();
		verify(repository).saveAll(anyList());
		assertThat(meters.get("site.access_log.save_failures").counter().count()).isEqualTo(2);
		assertThat(meters.get("site.access_log.queued").gauge().value()).isZero();
	}

	@Test
	void nothingToFlushSavesNothing() {
		recorder.flush();
		verify(repository, never()).saveAll(any());
	}

	@Test
	void deletesEntriesOlderThanTheRetention() {
		when(repository.deleteOlderThan(any())).thenReturn(3, 0);
		recorder.deleteExpired();
		recorder.deleteExpired();
		verify(repository, org.mockito.Mockito.times(2))
				.deleteOlderThan(OffsetDateTime.parse("2026-10-28T12:00:00Z"));
	}

	@Test
	void tracksPagesAndApiButNotFilesOrHealthChecks() {
		assertThat(AccessLogFilter.isTracked("/")).isTrue();
		assertThat(AccessLogFilter.isTracked("/blog/a-post")).isTrue();
		assertThat(AccessLogFilter.isTracked("/api/posts")).isTrue();
		assertThat(AccessLogFilter.isTracked("/api/admin/visitors")).isTrue();
		assertThat(AccessLogFilter.isTracked("/main-HVA5A57G.js")).isFalse();
		assertThat(AccessLogFilter.isTracked("/assets/logo.png")).isFalse();
		assertThat(AccessLogFilter.isTracked("/actuator/health")).isFalse();
		assertThat(AccessLogFilter.isTracked("/api/admin/logs")).isFalse();
	}

	@Test
	void acceptsOnlyCountryCodes() {
		assertThat(AccessLogFilter.country(" gb ")).isEqualTo("GB");
		assertThat(AccessLogFilter.country("T1")).isEqualTo("T1");
		assertThat(AccessLogFilter.country("XX")).isNull();
		assertThat(AccessLogFilter.country("GBR")).isNull();
		assertThat(AccessLogFilter.country(null)).isNull();
	}

	@Test
	void logBufferKeepsTheNewestLinesAndTrimsStackTraces() {
		LogBuffer buffer = new LogBuffer();
		Logger logger = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger("com.example.Thing");
		for (int i = 0; i < LogBuffer.CAPACITY + 5; i++) {
			buffer.add(new LoggingEvent("fqcn", logger, Level.DEBUG, "line " + i, null, null));
		}
		Throwable deep = new IllegalStateException("x".repeat(LogBuffer.MAX_STACK_CHARS));
		buffer.add(new LoggingEvent("fqcn", logger, Level.ERROR, "failed", deep, null));

		var all = buffer.since(0, Level.TRACE, Integer.MAX_VALUE);
		assertThat(all).hasSize(LogBuffer.CAPACITY);
		assertThat(all.getFirst().message()).isEqualTo("line 6");
		assertThat(all.getLast().logger()).isEqualTo("Thing");
		assertThat(all.getLast().stackTrace()).hasSize(LogBuffer.MAX_STACK_CHARS + 5).endsWith("\t...");
		assertThat(buffer.since(0, Level.ERROR, 10)).extracting(LogBuffer.LogLine::message).containsExactly("failed");
	}
}
