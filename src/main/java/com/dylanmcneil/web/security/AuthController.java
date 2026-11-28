package com.dylanmcneil.web.security;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Login and logout are handled by Spring Security's filters (see {@link SecurityConfig}). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	/** Who is signed in. The SPA calls this on start-up and after login/logout. */
	@GetMapping("/me")
	public AuthStatus me(@AuthenticationPrincipal @Nullable UserDetails user) {
		if (user == null) {
			return AuthStatus.ANONYMOUS;
		}
		boolean admin = user.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.anyMatch("ROLE_ADMIN"::equals);
		return new AuthStatus(true, user.getUsername(), admin);
	}

	public record AuthStatus(boolean authenticated, @Nullable String username, boolean admin) {
		static final AuthStatus ANONYMOUS = new AuthStatus(false, null, false);
	}
}
