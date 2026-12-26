package com.dylanmcneil.web.changelog;

import com.dylanmcneil.web.GitHubHttp;
import com.fasterxml.jackson.annotation.JsonIgnore;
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
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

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
 * <p>
 * A grouped Dependabot PR's title only counts its updates, so what it updated is read from its merge commit. That
 * response is large (it carries every package's release notes), so it is only asked for when a release has a grouped
 * PR not looked up before, and always in the background: no visitor waits for it. Until it succeeds, the changelog
 * goes without those details; a failure is retried after the next refresh.
 */
@Service
public class ChangelogService {

	static final Duration TTL = Duration.ofMinutes(15);
	static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(2);
	static final Duration READ_TIMEOUT = Duration.ofSeconds(20);
	static final int MAX_RELEASES = 50;
	static final int MAX_COMMITS = 100;

	private static final Logger LOG = LoggerFactory.getLogger(ChangelogService.class);

	/** A generated release-notes line: "* feat: dark mode by @someone in https://github.com/o/r/pull/8". */
	private static final Pattern CHANGE = Pattern.compile("^\\* (.+?) by @\\S+ in https://\\S+/pull/(\\d+)\\s*$");

	/** A Conventional Commit prefix: "feat: ", "fix(api)!: ", "build(deps): ". */
	private static final Pattern TYPE_PREFIX = Pattern.compile("^[a-z]+(\\([^)]*\\))?!?:\\s*");

	/** A grouped Dependabot PR: "Bump the npm-minor-patch group in /frontend with 7 updates". */
	private static final Pattern GROUP = Pattern.compile("^Bump the (\\S+) group\\b.* with (\\d+) updates$");

	/** The group on a PR that updates one package: "Bump marked from 1.0 to 1.1 in the npm-minor-patch group". */
	private static final Pattern GROUP_SUFFIX =
			Pattern.compile("^(Bump .+) in the \\S+ group(?: across \\d+ director(?:y|ies))?$");

	/** What the groups in dependabot.yml update, in words for visitors. */
	private static final Map<String, String> GROUP_CONTENTS = Map.of(
			"npm-minor-patch", "frontend packages",
			"angular", "Angular packages",
			"e2e-minor-patch", "end-to-end test packages",
			"gradle-minor-patch", "backend packages",
			"actions", "GitHub Actions",
			"scanners", "security scanners");

	/** The PR a squash merge came from, at the end of the commit's first line: "feat: dark mode (#8)". */
	private static final Pattern MERGED_PR = Pattern.compile("\\(#(\\d+)\\)$");

	/**
	 * Dependabot's line for each package in a group: "Updates `marked` from 18.4.1 to 18.4.2". GitHub wraps long lines
	 * in squash commits, so any space may be a line break. Docker digests are in backticks too.
	 */
	private static final Pattern UPDATE = Pattern.compile(
			"^Updates\\s+`([^`\\s]+)`\\s+from\\s+`?([^`\\s]+)`?\\s+to\\s+`?([^`\\s]+)`?\\s*$", Pattern.MULTILINE);

	private final RestClient github;
	private final String owner;
	private final String name;
	private final Clock clock;
	private final Executor refresher;
	private final AtomicBoolean refreshing = new AtomicBoolean();

	/** Null until a fetch succeeds. */
	private volatile @Nullable List<Release> cached;
	private volatile Instant nextFetch = Instant.MIN;
	/** Whether the last refresh listed grouped PRs that have not been looked up. */
	private volatile boolean lookUpDue;
	/** What each grouped PR updated, by PR number; empty if its commit was not found. */
	private final Map<Integer, List<Update>> groupUpdates = new ConcurrentHashMap<>();

	@Autowired
	public ChangelogService(@Value("${site.github.api-url:https://api.github.com}") String apiUrl,
			@Value("${site.github.repo:dylanmcneil/dm-web}") String repo,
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
				current = cached;
			}
			if (current == null) {
				return List.of();
			}
		}
		if ((due() || lookUpDue) && refreshing.compareAndSet(false, true)) {
			try {
				refresher.execute(() -> {
					try {
						if (due()) {
							refresh();
						}
						if (lookUpDue) {
							lookUpDue = false;
							lookUpGroups();
						}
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
			List<Release> list = Objects.requireNonNullElse(releases, List.<GitHubRelease>of()).stream()
					.filter(r -> !r.draft() && !r.prerelease() && r.publishedAt() != null)
					.map(GitHubRelease::toRelease)
					.toList();
			cached = withUpdates(list);
			lookUpDue = !groupsNotLookedUp(list).isEmpty();
			nextFetch = now.plus(TTL);
		} catch (RestClientException e) {
			LOG.warn("Could not fetch GitHub releases for {}/{}; serving the last good list", owner, name, e);
			// Back off so a GitHub outage does not mean a slow call on every visit; sooner if there is nothing to show
			nextFetch = now.plus(cached == null ? RETRY_AFTER_FAILURE : TTL);
		}
	}

	private Set<Integer> groupsNotLookedUp(List<Release> releases) {
		return releases.stream()
				.flatMap(r -> r.changes().stream())
				.filter(Change::grouped)
				.map(Change::pr)
				.filter(pr -> !groupUpdates.containsKey(pr))
				.collect(Collectors.toSet());
	}

	/** Adds what the grouped PRs updated to the cached list. Holds no lock, as visitors may be waiting on it. */
	private void lookUpGroups() {
		List<Release> releases = Objects.requireNonNullElse(cached, List.of());
		Set<Integer> unknown = groupsNotLookedUp(releases);
		try {
			List<GitHubCommit> commits = github.get()
					.uri("/repos/{owner}/{name}/commits?per_page={n}", owner, name, MAX_COMMITS)
					.retrieve()
					.body(new ParameterizedTypeReference<List<GitHubCommit>>() { });
			for (GitHubCommit c : Objects.requireNonNullElse(commits, List.<GitHubCommit>of())) {
				String message = c.commit().message();
				Matcher pr = MERGED_PR.matcher(message.lines().findFirst().orElse("").strip());
				if (pr.find() && unknown.remove(Integer.valueOf(pr.group(1)))) {
					groupUpdates.put(Integer.valueOf(pr.group(1)), updates(message));
				}
			}
			// Too old to be in the list: do not ask again
			unknown.forEach(pr -> groupUpdates.put(pr, List.of()));
			cached = withUpdates(releases);
		} catch (RestClientException e) {
			LOG.warn("Could not fetch GitHub commits for {}/{}; grouped updates are listed without details",
					owner, name, e);
		}
	}

	private List<Release> withUpdates(List<Release> releases) {
		return releases.stream()
				.map(r -> new Release(r.version(), r.publishedAt(), r.changes().stream()
						.map(c -> new Change(c.text(), c.pr(),
								groupUpdates.getOrDefault(c.pr(), List.of()), c.grouped()))
						.toList()))
				.toList();
	}

	/** The packages a grouped Dependabot commit says it updates. */
	static List<Update> updates(String commitMessage) {
		return UPDATE.matcher(commitMessage).results()
				.map(m -> new Update(m.group(1), m.group(2), m.group(3)))
				.distinct()
				.toList();
	}

	/** The PR titles in generated release notes, without their Conventional Commit prefix. */
	static List<Change> changes(@Nullable String body) {
		if (body == null) {
			return List.of();
		}
		return body.lines()
				.map(CHANGE::matcher)
				.filter(Matcher::matches)
				.map(m -> change(m.group(1), Integer.parseInt(m.group(2))))
				.toList();
	}

	private static Change change(String title, int pr) {
		String text = describe(title);
		Matcher group = GROUP.matcher(text);
		if (group.matches()) {
			String contents = GROUP_CONTENTS.getOrDefault(group.group(1), "packages");
			return new Change("Update " + group.group(2) + " " + contents, pr, List.of(), true);
		}
		return new Change(GROUP_SUFFIX.matcher(text).replaceFirst("$1"), pr, List.of(), false);
	}

	private static String describe(String title) {
		String text = TYPE_PREFIX.matcher(title.strip()).replaceFirst("");
		return text.isEmpty() ? title.strip() : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
	}

	public record Release(String version, OffsetDateTime publishedAt, List<Change> changes) {
	}

	/** A merged PR. {@code updates} is what a grouped dependency PR updated, if known; empty for any other. */
	public record Change(String text, int pr, List<Update> updates, @JsonIgnore boolean grouped) {
	}

	/** A dependency's version change. */
	public record Update(String name, String from, String to) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record GitHubCommit(Commit commit) {

		@JsonIgnoreProperties(ignoreUnknown = true)
		record Commit(String message) {
		}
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
