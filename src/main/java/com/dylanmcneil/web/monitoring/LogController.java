package com.dylanmcneil.web.monitoring;

import ch.qos.logback.classic.Level;
import com.dylanmcneil.web.monitoring.LogBuffer.LogLine;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The admin Logs tab: recent application log lines. Admin only (everything under /api/admin, see SecurityConfig). */
@RestController
public class LogController {

	private final LogBuffer buffer;

	public LogController(LogBuffer buffer) {
		this.buffer = buffer;
	}

	/**
	 * Lines newer than {@code after} (0 for all that are kept) at {@code level} or above, oldest first. The Logs
	 * tab polls with the last id it has, so it only fetches what is new.
	 */
	@GetMapping("/api/admin/logs")
	public List<LogLine> logs(@RequestParam(defaultValue = "0") long after,
			@RequestParam(defaultValue = "TRACE") String level,
			@RequestParam(defaultValue = "500") int limit) {
		int capped = Math.clamp(limit, 1, LogBuffer.CAPACITY);
		return buffer.since(after, Level.toLevel(level, Level.TRACE), capped);
	}
}
