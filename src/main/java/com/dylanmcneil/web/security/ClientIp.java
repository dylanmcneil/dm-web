package com.dylanmcneil.web.security;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The client address that rate limits are keyed on.
 * <p>
 * Behind Render, {@code getRemoteAddr()} comes from the leftmost {@code X-Forwarded-For} entry
 * ({@code server.forward-headers-strategy}). Render's proxy appends to that header instead of replacing it, so the
 * leftmost entry is whatever the client sent, and a client could dodge a limit by sending a new value each time.
 * Set {@code site.client-ip-header} to a header the edge proxy overwrites (in prod {@code True-Client-IP}, which
 * Cloudflare sets in front of Render) and it is used instead; without it, or if a request lacks it, the remote
 * address is used.
 */
@Component
public class ClientIp {

	private final @Nullable String header;

	public ClientIp(@Value("${site.client-ip-header:}") String header) {
		this.header = header.isBlank() ? null : header.strip();
	}

	public String of(HttpServletRequest request) {
		if (header != null) {
			String value = request.getHeader(header);
			if (value != null && !value.isBlank()) {
				return value.strip();
			}
		}
		return request.getRemoteAddr();
	}
}
