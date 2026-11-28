package com.dylanmcneil.web.changelog;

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
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The site's GitHub releases, for the changelog page. Each release's changes come from its generated
 * "What's Changed" notes (one line per merged PR). Fetched server side and cached for {@link #TTL}, like the
 * projects list. The repo is public; an optional read-only token in {@code GITHUB_TOKEN} lifts GitHub's
 * unauthenticated rate limit. If GitHub fails, the last good list is served.
 * <p>
 * GitHub's releases endpoint renders every release body, so it is often slower than the other GitHub calls: reads
 * time out after {@link #READ_TIMEOUT} rather than {@link GitHubHttp#TIMEOUT}. Once a list has loaded, visitors
 * never wait on GitHub: a stale list is served at once while one background refresh replaces it. Only the first
 * load is waited on, and until one succeeds GitHub is asked again after {@link #RETRY_AFTER_FAILURE}, not a TTL.
 */
@Service
public class ChangelogService {

	static final Duration TTL = Duration.ofMinutes(15);
	static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(2);
	static final Duration READ_TIMEOUT = Duration.ofSeconds(20);
	static final int MAX_RELEASES = 50;

	private static final Logger LOG = LoggerFactory.getLogger(ChangelogService.class);

	/** A generated release-notes line: "* feat: dark mode by @someone in https://github.com/o/r/pull/8". */
	private static final Pattern CHANGE = Pattern.compile("^\\* (.+?) by @\\S+ in https://\\S+/pull/(\\d+)\\s*$");

	/** A Conventional Commit prefix: "feat: ", "fix(api)!: ", "build(deps): ". */
	private static final Pattern TYPE_PREFIX = Pattern.compile("^[a-z]+(\\([^)]*\\))?!?:\\s*");

	private final RestClient github;
	private final String owner;
	private final String name;
	private final Clock clock;
	private final Executor refresher;
	private final AtomicBoolean refreshing = new AtomicBoolean();

	/** Null until a fetch succeeds. */
	private volatile @Nullable List<Release> cached;
	private volatile Instant nextFetch = Instant.MIN;

	@Autowired
	public ChangelogService(@Value("${site.github.api-url:https://api.github.com}") String apiUrl,
			@Value("${site.github.repo:dylanmcneil/dylanmcneil-web}") String repo,
			@Value("${site.github.token:}") String token, ObservationRegistry observations) {
		this(GitHubHttp.builder(apiUrl, READ_TIMEOUT, observations), repo, token, Clock.systemUTC(),
				task -> Thread.ofVirtual().name("changelog-refresh").start(task));
	}

	ChangelogService(RestClient.Builder builder, String repo, String token, Clock clock, Executor refresher) {
		builder.defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
				.defaultHeader(HttpHeaders.USER_AGENT, "dylanmcneil-web");
		if (!token.isBlank()) {
			builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.strip());
		}
		this.github = builder.build();
		// Separate path variables: "owner/name" as one would have its slash encoded
		String[] parts = repo.split("/", 2);
		if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
			throw new IllegalArgumentException("site.github.repo must be owner/name, was: " + repo);
		}
		this.owner = parts[0];
		this.name = parts[1];
		this.clock = clock;
		this.refresher = refresher;
	}

	/** Published releases, newest first. */
	public List<Release> releases() {
		List<Release> current = cached;
		if (current == null) {
			// Nothing to serve yet: wait for one fetch, shared by everyone arriving meanwhile
			synchronized (this) {
				if (cached == null && due()) {
					refresh();
				}
				return Objects.requireNonNullElse(cached, List.of());
			}
		}
		if (due() && refreshing.compareAndSet(false, true)) {
			try {
				refresher.execute(() -> {
					try {
						refresh();
					} finally {
						refreshing.set(false);
					}
				});
			} catch (RejectedExecutionException e) {
				refreshing.set(false);
			}
		}
		return current;
	}

	private boolean due() {
		return !clock.instant().isBefore(nextFetch);
	}

	private synchronized void refresh() {
		Instant now = clock.instant();
		try {
			List<GitHubRelease> releases = github.get()
					.uri("/repos/{owner}/{name}/releases?per_page={n}", owner, name, MAX_RELEASES)
					.retrieve()
					.body(new ParameterizedTypeReference<List<GitHubRelease>>() { });
			cached = Objects.requireNonNullElse(releases, List.<GitHubRelease>of()).stream()
					.filter(r -> !r.draft() && !r.prerelease() && r.publishedAt() != null)
					.map(GitHubRelease::toRelease)
					.toList();
			nextFetch = now.plus(TTL);
		} catch (RestClientException e) {
			LOG.warn("Could not fetch GitHub releases for {}/{}; serving the last good list", owner, name, e);
			// Back off so a GitHub outage does not mean a slow call on every visit; sooner if there is nothing to show
			nextFetch = now.plus(cached == null ? RETRY_AFTER_FAILURE : TTL);
		}
	}

	/** The PR titles in generated release notes, without their Conventional Commit prefix. */
	static List<Change> changes(@Nullable String body) {
		if (body == null) {
			return List.of();
		}
		return body.lines()
				.map(CHANGE::matcher)
				.filter(Matcher::matches)
				.map(m -> new Change(describe(m.group(1)), Integer.parseInt(m.group(2))))
				.toList();
	}

	private static String describe(String title) {
		String text = TYPE_PREFIX.matcher(title.strip()).replaceFirst("");
		return text.isEmpty() ? title.strip() : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
	}

	public record Release(String version, OffsetDateTime publishedAt, List<Change> changes) {
	}

	public record Change(String text, int pr) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record GitHubRelease(
			@JsonProperty("tag_name") String tagName,
			@JsonProperty("published_at") @Nullable OffsetDateTime publishedAt,
			@Nullable String body,
			boolean draft,
			boolean prerelease) {

		Release toRelease() {
			String version = tagName.startsWith("v") ? tagName.substring(1) : tagName;
			return new Release(version, Objects.requireNonNull(publishedAt), changes(body));
		}
	}
}
