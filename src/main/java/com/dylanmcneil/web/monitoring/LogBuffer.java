package com.dylanmcneil.web.monitoring;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/**
 * Keeps the application's most recent log lines in memory for the admin Logs tab. It attaches itself to the
 * root Logback logger when the context starts, so lines logged before that (early startup) are not captured,
 * and everything is lost on restart: Render's own log stream remains the full record.
 */
@Component
public class LogBuffer implements InitializingBean, DisposableBean {

	/** Lines kept; the oldest are dropped first. */
	static final int CAPACITY = 2_000;

	/** Longest stack trace kept per line. */
	static final int MAX_STACK_CHARS = 8_000;

	private final Deque<LogLine> lines = new ArrayDeque<>();
	private final Appender appender = new Appender();
	private long nextId = 1;

	@Override
	public void afterPropertiesSet() {
		LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
		appender.setContext(context);
		appender.setName("admin-log-buffer");
		appender.start();
		context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
	}

	@Override
	public void destroy() {
		LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
		context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(appender);
		appender.stop();
	}

	/**
	 * The newest {@code limit} lines with an id above {@code after} and a level of at least {@code minLevel},
	 * returned oldest first.
	 */
	public synchronized List<LogLine> since(long after, Level minLevel, int limit) {
		List<LogLine> found = new ArrayList<>();
		Iterator<LogLine> newestFirst = lines.descendingIterator();
		while (newestFirst.hasNext() && found.size() < limit) {
			LogLine line = newestFirst.next();
			if (line.id() <= after) {
				break;
			}
			if (Level.toLevel(line.level()).isGreaterOrEqual(minLevel)) {
				found.add(line);
			}
		}
		return found.reversed();
	}

	synchronized void add(ILoggingEvent event) {
		if (lines.size() >= CAPACITY) {
			lines.removeFirst();
		}
		String loggerName = event.getLoggerName();
		lines.addLast(new LogLine(nextId++, Instant.ofEpochMilli(event.getTimeStamp()), event.getLevel().toString(),
				loggerName.substring(loggerName.lastIndexOf('.') + 1), loggerName, event.getThreadName(),
				event.getFormattedMessage(), event.getMDCPropertyMap().get(AccessLogFilter.REQUEST_ID_MDC),
				stackTrace(event.getThrowableProxy())));
	}

	private static @Nullable String stackTrace(@Nullable IThrowableProxy proxy) {
		if (proxy == null) {
			return null;
		}
		String trace = ThrowableProxyUtil.asString(proxy);
		return trace.length() > MAX_STACK_CHARS ? trace.substring(0, MAX_STACK_CHARS) + "\n\t..." : trace;
	}

	/** One log line. {@code requestId} links it to the request being handled, if any (see AccessLogFilter). */
	public record LogLine(long id, Instant at, String level, String logger, String loggerName, String thread,
			String message, @Nullable String requestId, @Nullable String stackTrace) {
	}

	private final class Appender extends AppenderBase<ILoggingEvent> {
		@Override
		protected void append(ILoggingEvent event) {
			add(event);
		}
	}
}
