package com.dylanmcneil.web.project;

import com.dylanmcneil.web.GitHubHttp;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.micrometer.observation.ObservationRegistry;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * The site owner's public GitHub repositories, for the projects list on the home page. Fetched server side and
 * cached for {@link #TTL}, so visitors never call GitHub themselves. If GitHub fails, the last good list is served.
 * <p>
 * Requests send {@code GITHUB_TOKEN} when it is set. Unauthenticated, GitHub allows 60 requests an hour per IP, and
 * the host's outbound IP is shared with other sites, so that allowance is often already spent ("403 rate limit
 * exceeded"). Authenticated requests count against the token's own 5,000 an hour instead.
 * <p>
 * Calls to GitHub time out after {@link GitHubHttp#TIMEOUT}. Visitors wait on {@link #projects()} while it
 * refreshes, so without a timeout a hung connection would stall the home page's projects for everyone.
 */
@Service
public class ProjectService {

	static final Duration TTL = Duration.ofHours(1);
	static final int MAX_PROJECTS = 6;

	private static final Logger LOG = LoggerFactory.getLogger(ProjectService.class);

	private final RestClient github;
	private final String user;
	private final Clock clock;

	private volatile List<Project> cached = List.of();
	private volatile Instant fetchedAt = Instant.MIN;

	@Autowired
	public ProjectService(@Value("${site.github.api-url:https://api.github.com}") String apiUrl,
			@Value("${site.github.user:dylanmcneil}") String user,
			@Value("${site.github.token:}") String token, ObservationRegistry observations) {
		this(GitHubHttp.builder(apiUrl, observations), user, token, Clock.systemUTC());
	}

	ProjectService(RestClient.Builder builder, String user, String token, Clock clock) {
		builder.defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
				.defaultHeader(HttpHeaders.USER_AGENT, "dylanmcneil-web");
		if (!token.isBlank()) {
			builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.strip());
		}
		this.github = builder.build();
		this.user = user;
		this.clock = clock;
	}

	/** Recently pushed, original (not forked or archived) public repos. */
	public synchronized List<Project> projects() {
		Instant now = clock.instant();
		if (fetchedAt.plus(TTL).isAfter(now)) {
			return cached;
		}
		try {
			List<Repo> repos = github.get()
					.uri("/users/{user}/repos?sort=pushed&per_page=30", user)
					.retrieve()
					.body(new ParameterizedTypeReference<List<Repo>>() { });
			cached = Objects.requireNonNullElse(repos, List.<Repo>of()).stream()
					.filter(r -> !r.fork() && !r.archived())
					.limit(MAX_PROJECTS)
					.map(Repo::toProject)
					.toList();
		} catch (RestClientException e) {
			LOG.warn("Could not fetch GitHub repos for {}; serving the last good list", user, e);
		}
		// Cache failures too, so a GitHub outage does not mean a slow call on every visit
		fetchedAt = now;
		return cached;
	}

	public record Project(String name, @Nullable String description, String url, @Nullable String language,
			int stars, @Nullable OffsetDateTime pushedAt) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Repo(
			String name,
			@Nullable String description,
			@JsonProperty("html_url") String htmlUrl,
			@Nullable String language,
			@JsonProperty("stargazers_count") int stars,
			@JsonProperty("pushed_at") @Nullable OffsetDateTime pushedAt,
			boolean fork,
			boolean archived) {

		Project toProject() {
			return new Project(name, description, htmlUrl, language, stars, pushedAt);
		}
	}
}
