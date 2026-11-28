package com.dylanmcneil.web.monitoring;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;

/**
 * One request made to the site: who made it (IP, signed-in user, visit), where from (country, referer), and what. A
 * page the SPA navigated to without asking the server for it is recorded as method {@code VIEW} with that page's path.
 */
@Entity
@Table(name = "access_log")
public class AccessLogEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private OffsetDateTime at;

	@Column(name = "request_id", nullable = false, length = 36)
	private String requestId;

	@Column(nullable = false, length = 10)
	private String method;

	@Column(nullable = false, length = 500)
	private String path;

	@Column(nullable = false)
	private int status;

	@Column(name = "duration_ms", nullable = false)
	private int durationMs;

	@Column(name = "client_ip", nullable = false, length = 45)
	private String clientIp;

	@Column(length = 2)
	private @Nullable String country;

	@Column(length = 500)
	private @Nullable String referer;

	@Column(name = "user_agent", length = 500)
	private @Nullable String userAgent;

	@Column(length = 80)
	private @Nullable String username;

	/** The visit (browser session) the request belongs to: see {@link AccessLogFilter#VISIT_COOKIE}. */
	@Column(name = "visit_id", length = 36)
	private @Nullable String visitId;

	protected AccessLogEntry() {
	}

	AccessLogEntry(OffsetDateTime at, String requestId, Request request, int status, int durationMs) {
		this.at = at;
		this.requestId = requestId;
		this.method = request.method();
		this.path = request.path();
		this.status = status;
		this.durationMs = durationMs;
		this.clientIp = request.clientIp();
		this.country = request.country();
		this.referer = request.referer();
		this.userAgent = request.userAgent();
		this.username = request.username();
		this.visitId = request.visitId();
	}

	/** What the client sent, already trimmed to the column sizes. */
	record Request(String method, String path, String clientIp, @Nullable String country, @Nullable String referer,
			@Nullable String userAgent, @Nullable String username, @Nullable String visitId) {
	}

	public Long getId() {
		return id;
	}

	public OffsetDateTime getAt() {
		return at;
	}

	public String getRequestId() {
		return requestId;
	}

	public String getMethod() {
		return method;
	}

	public String getPath() {
		return path;
	}

	public int getStatus() {
		return status;
	}

	public int getDurationMs() {
		return durationMs;
	}

	public String getClientIp() {
		return clientIp;
	}

	public @Nullable String getCountry() {
		return country;
	}

	public @Nullable String getReferer() {
		return referer;
	}

	public @Nullable String getUserAgent() {
		return userAgent;
	}

	public @Nullable String getUsername() {
		return username;
	}

	public @Nullable String getVisitId() {
		return visitId;
	}
}
