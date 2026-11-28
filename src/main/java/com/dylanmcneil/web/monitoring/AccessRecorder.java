package com.dylanmcneil.web.monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Saves access log entries off the request path: {@link #record} only queues an entry, and {@link #flush}
 * writes the queue to the database every couple of seconds. If the database falls behind and the queue fills,
 * new entries are dropped rather than slowing the site down. Entries older than the retention are deleted daily.
 */
@Component
public class AccessRecorder {

	static final int QUEUE_CAPACITY = 10_000;

	private static final Logger LOG = LoggerFactory.getLogger(AccessRecorder.class);

	private final AccessLogRepository repository;
	private final Duration retention;
	private final Clock clock;
	private final BlockingQueue<AccessLogEntry> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
	private final Counter dropped;
	private final Counter lost;

	@Autowired
	public AccessRecorder(AccessLogRepository repository,
			@Value("${monitoring.access.retention:30d}") Duration retention, MeterRegistry meters) {
		this(repository, retention, Clock.systemUTC(), meters);
	}

	AccessRecorder(AccessLogRepository repository, Duration retention, Clock clock, MeterRegistry meters) {
		this.repository = repository;
		this.retention = retention;
		this.clock = clock;
		Gauge.builder("site.access_log.queued", queue, BlockingQueue::size)
				.description("Access log entries waiting to be saved").register(meters);
		this.dropped = Counter.builder("site.access_log.dropped")
				.description("Access log entries dropped because the queue was full").register(meters);
		this.lost = Counter.builder("site.access_log.save_failures")
				.description("Access log entries that could not be saved").register(meters);
	}

	/** Queues the entry; returns false if the queue is full and it was dropped. */
	public boolean record(AccessLogEntry entry) {
		boolean queued = queue.offer(entry);
		if (!queued) {
			dropped.increment();
		}
		return queued;
	}

	@Scheduled(fixedDelayString = "${monitoring.access.flush-interval:2s}")
	public synchronized void flush() {
		List<AccessLogEntry> batch = new ArrayList<>();
		queue.drainTo(batch);
		if (batch.isEmpty()) {
			return;
		}
		try {
			repository.saveAll(batch);
		} catch (RuntimeException e) {
			lost.increment(batch.size());
			LOG.warn("Could not save {} access log entries", batch.size(), e);
		}
	}

	@Scheduled(initialDelayString = "1m", fixedDelayString = "1d")
	public void deleteExpired() {
		int deleted = repository.deleteOlderThan(OffsetDateTime.now(clock).minus(retention));
		if (deleted > 0) {
			LOG.info("Deleted {} access log entries older than {}", deleted, retention);
		}
	}
}
