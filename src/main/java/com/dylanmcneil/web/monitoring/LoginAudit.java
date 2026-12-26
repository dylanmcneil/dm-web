package com.dylanmcneil.web.monitoring;

import com.dylanmcneil.web.DbText;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The audit of admin logins: every successful one is saved to {@code admin_login} with when, from which IP and
 * country, and with which browser, and the admin Overview lists the latest. Unlike the access log
 * ({@link AccessRecorder}), a login is written before it is answered rather than queued, so none is dropped or lost to
 * a restart, and it is kept for a year rather than a month.
 */
@RestController
@RequestMapping("/api/admin/logins")
public class LoginAudit {

	/** Logins listed at a time. */
	static final int PAGE = 20;
	/** The longest a login waits for its row to be saved; the connection pool alone would wait 30 seconds. */
	static final Duration SAVE_TIMEOUT = Duration.ofSeconds(2);

	private static final Logger LOG = LoggerFactory.getLogger(LoginAudit.class);

	private final JdbcClient jdbc;
	private final Duration retention;
	private final Clock clock;

	@Autowired
	public LoginAudit(JdbcClient jdbc, @Value("${monitoring.logins.retention:365d}") Duration retention) {
		this(jdbc, retention, Clock.systemUTC());
	}

	LoginAudit(JdbcClient jdbc, Duration retention, Clock clock) {
		this.jdbc = jdbc;
		this.retention = retention;
		this.clock = clock;
	}

	/**
	 * Saves a successful login. If the database refuses it, or takes longer than {@link #SAVE_TIMEOUT}, the login still
	 * goes ahead: the log line, written either way, may then be the only record.
	 */
	public void record(String username, String clientIp, HttpServletRequest request) {
		LOG.info("Admin login by {} from {}", username, clientIp);
		String agent = AccessLogFilter.clipOrNull(request.getHeader(HttpHeaders.USER_AGENT), 500);
		String country = AccessLogFilter.country(request.getHeader(AccessLogFilter.COUNTRY_HEADER));
		OffsetDateTime at = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
		Runnable save = () -> jdbc
				.sql("insert into admin_login (at, username, client_ip, country, user_agent) values (?, ?, ?, ?, ?)")
				.params(at, AccessLogFilter.clip(username, 80), AccessLogFilter.clip(clientIp, 45), country,
						DbText.ofNullable(agent))
				.update();
		try {
			CompletableFuture.runAsync(save, Thread::startVirtualThread)
					.orTimeout(SAVE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
					.join();
		} catch (RuntimeException e) {
			LOG.error("Could not save the admin login to the audit", e);
		}
	}

	/**
	 * Logins newest first, {@value #PAGE} at a time: pass the last id seen as {@code before} for the next page. Admin
	 * only, like everything under {@code /api/admin}.
	 */
	@GetMapping
	public List<Login> logins(@RequestParam(required = false) @Nullable Long before) {
		return jdbc.sql("""
				select id, at, username, client_ip, country, user_agent
				from admin_login where id < ? order by id desc limit ?""")
				.params(before == null ? Long.MAX_VALUE : before, PAGE)
				.query((rs, _) -> new Login(rs.getLong("id"), rs.getObject("at", OffsetDateTime.class),
						rs.getString("username"), rs.getString("client_ip"), rs.getString("country"),
						rs.getString("user_agent")))
				.list();
	}

	@Scheduled(initialDelayString = "1m", fixedDelayString = "1d")
	public void deleteExpired() {
		int deleted = jdbc.sql("delete from admin_login where at < ?")
				.param(OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).minus(retention)).update();
		if (deleted > 0) {
			LOG.info("Deleted {} admin logins older than {}", deleted, retention);
		}
	}

	public record Login(long id, OffsetDateTime at, String username, String ip, @Nullable String country,
			@Nullable String userAgent) {
	}
}
