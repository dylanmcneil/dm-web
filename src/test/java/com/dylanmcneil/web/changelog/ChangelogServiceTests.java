package com.dylanmcneil.web.changelog;

import com.dylanmcneil.web.changelog.ChangelogService.Change;
import com.dylanmcneil.web.changelog.ChangelogService.Release;
import com.dylanmcneil.web.changelog.ChangelogService.Update;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ChangelogServiceTests {

	private static final String URL = "https://api.github.test/repos/octo/site/releases?per_page=50";

	private static final String RELEASES = """
			[
				{"tag_name": "v1.2.0", "published_at": "2026-11-26T00:46:44Z", "draft": false, "prerelease": false,
					"body": "%s"},
				{"tag_name": "v1.3.0", "published_at": null, "draft": true, "prerelease": false, "body": "x"},
				{"tag_name": "v1.2.1-rc.1", "published_at": "2026-11-26T01:00:00Z", "draft": false,
					"prerelease": true, "body": null},
				{"tag_name": "v1.0.0", "published_at": "2026-11-25T23:40:39Z", "draft": false, "prerelease": false,
					"body": null, "assets": []}
			]""".formatted(jsonLines("""
			Docker image: `ghcr.io/octo/site:1.2.0`

			## What's Changed
			* feat: home page and blog by @octo in https://github.com/octo/site/pull/10
			* fix(api)!: drop old route by @octo in https://github.com/octo/site/pull/11

			**Full Changelog**: https://github.com/octo/site/compare/v1.1.0...v1.2.0"""));

	private static final String COMMITS_URL = "https://api.github.test/repos/octo/site/commits?per_page=100";

	/** One release, of two grouped Dependabot PRs. */
	private static final String GROUPED_RELEASE = """
			[{"tag_name": "v1.0.1", "published_at": "2026-11-26T00:46:44Z", "draft": false, "prerelease": false,
				"body": "%s"}]""".formatted(jsonLines("""
			* build(deps): Bump the npm-minor-patch group in /frontend with 2 updates \
			by @dependabot[bot] in https://github.com/octo/site/pull/12
			* ci(deps): Bump the actions group with 3 updates \
			by @dependabot[bot] in https://github.com/octo/site/pull/9"""));

	/** The merge commit of the first of them; the other's is too old to be listed. */
	private static final String COMMITS = """
			[{"sha": "b", "commit": {"message": "fix: something else (#13)\\n\\nUpdates `no` from 1 to 2"}},
				{"sha": "a", "commit": {"message": "%s"}}]""".formatted(jsonLines("""
			build(deps): Bump the npm-minor-patch group in /frontend with 2 updates (#12)

			Updates `marked` from 18.4.1 to 18.4.2
			Updates `eslint` from 10.16.0 to 10.17.0"""));

	private static Change plain(String text, int pr) {
		return new Change(text, pr, List.of(), false);
	}

	private static Change grouped(String text, int pr, Update... updates) {
		return new Change(text, pr, List.of(updates), true);
	}

	/** The text as the inside of a JSON string: its line breaks escaped. */
	private static String jsonLines(String text) {
		return text.replace("\n", "\\n");
	}

	/** A clock the test can move forward. */
	static final class MutableClock extends Clock {
		private Instant now = Instant.parse("2026-11-26T12:00:00Z");

		void advance(Duration d) {
			now = now.plus(d);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}

	private final MutableClock clock = new MutableClock();

	/** Background refreshes, held until the test runs them. */
	private final Queue<Runnable> refreshes = new ArrayDeque<>();

	private void runRefreshes() {
		for (Runnable r; (r = refreshes.poll()) != null; ) {
			r.run();
		}
	}

	private record Setup(MockRestServiceServer github, ChangelogService service) {
	}

	private Setup setUp(String token) {
		RestClient.Builder builder = RestClient.builder().baseUrl("https://api.github.test");
		MockRestServiceServer github = MockRestServiceServer.bindTo(builder).build();
		return new Setup(github, new ChangelogService(builder, "octo/site", token, clock, refreshes::add));
	}

	@Test
	void listsPublishedReleasesWithTheirChanges() {
		Setup s = setUp(" secret ");
		s.github().expect(once(), requestTo(URL))
				.andExpect(header("Authorization", "Bearer secret"))
				.andExpect(header("User-Agent", "dylanmcneil-web"))
				.andRespond(withSuccess(RELEASES, MediaType.APPLICATION_JSON));

		List<Release> releases = s.service().releases();

		assertThat(releases).extracting(Release::version).containsExactly("1.2.0", "1.0.0");
		assertThat(releases.getFirst().changes()).containsExactly(
				plain("Home page and blog", 10), plain("Drop old route", 11));
		assertThat(releases.getLast().changes()).isEmpty();
		s.github().verify();
	}

	@Test
	void sendsNoAuthorizationWithoutAToken() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL))
				.andExpect(headerDoesNotExist("Authorization"))
				.andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
		assertThat(s.service().releases()).isEmpty();
		s.github().verify();
	}

	@Test
	void cachesThenServesTheLastGoodListWhenGitHubFails() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(RELEASES, MediaType.APPLICATION_JSON));
		s.service().releases();
		clock.advance(ChangelogService.TTL.minusMinutes(1));
		assertThat(s.service().releases()).hasSize(2);
		s.github().verify();

		s.github().reset();
		s.github().expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
		clock.advance(Duration.ofMinutes(1));
		assertThat(s.service().releases()).hasSize(2);
		runRefreshes();
		// The failure is cached too, so GitHub is not asked again on the next visit
		assertThat(s.service().releases()).hasSize(2);
		assertThat(refreshes).isEmpty();
		s.github().verify();
	}

	@Test
	void servesTheStaleListAtOnceWhileOneBackgroundRefreshRuns() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(RELEASES, MediaType.APPLICATION_JSON));
		assertThat(s.service().releases()).hasSize(2);
		s.github().verify();

		s.github().reset();
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
		clock.advance(ChangelogService.TTL);
		// Neither visit waits on GitHub, and only one refresh is started
		assertThat(s.service().releases()).hasSize(2);
		assertThat(s.service().releases()).hasSize(2);
		assertThat(refreshes).hasSize(1);

		runRefreshes();
		assertThat(s.service().releases()).isEmpty();
		s.github().verify();
	}

	@Test
	void retriesSoonerWhenNothingHasLoadedYet() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));
		assertThat(s.service().releases()).isEmpty();
		clock.advance(ChangelogService.RETRY_AFTER_FAILURE.minusSeconds(1));
		assertThat(s.service().releases()).isEmpty();
		s.github().verify();

		s.github().reset();
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(RELEASES, MediaType.APPLICATION_JSON));
		clock.advance(Duration.ofSeconds(1));
		assertThat(s.service().releases()).hasSize(2);
		s.github().verify();
	}

	@Test
	void rejectsARepoWithoutAnOwner() {
		assertThatThrownBy(() -> new ChangelogService(RestClient.builder(), "site", "", clock, Runnable::run))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void parsesOnlyGeneratedChangeLines() {
		assertThat(ChangelogService.changes(null)).isEmpty();
		assertThat(ChangelogService.changes("""
				* Bump the actions group with 7 updates by @dependabot[bot] in https://github.com/o/r/pull/4
				* Add CI badge by @octo in https://github.com/o/r/pull/1
				* not a generated line
				**Full Changelog**: https://github.com/o/r/commits/v1.0.0""")).containsExactly(
				grouped("Update 7 GitHub Actions", 4), plain("Add CI badge", 1));
	}

	@Test
	void describesDependabotGroupsInWords() {
		assertThat(ChangelogService.changes("""
				* build(deps): Bump the new-group group across 1 directory with 2 updates \
				by @dependabot[bot] in https://github.com/o/r/pull/3
				* build(deps): Bump trivy from 0.76.2 to 0.77.0 in /tools in the scanners group across 1 directory \
				by @dependabot[bot] in https://github.com/o/r/pull/2
				* build(deps): Bump marked from 18.3.0 to 18.4.0 in the npm-minor-patch group \
				by @dependabot[bot] in https://github.com/o/r/pull/1""")).containsExactly(
				grouped("Update 2 packages", 3), plain("Bump trivy from 0.76.2 to 0.77.0 in /tools", 2),
				plain("Bump marked from 18.3.0 to 18.4.0", 1));
	}

	@Test
	void readsUpdatesFromACommitMessage() {
		assertThat(ChangelogService.updates("""
				build(deps): Bump the x group with 3 updates (#1)

				Bumps the x group with 3 updates:
				Updates `@angular/core` from 22.3.3 to 22.3.4
				<li>Updates `other` from 1 to 2</li>
				Updates `org.example.a.long.group.name:and-a-long-artifact-name` from
				1.0.0 to 1.0.1
				Updates `node` from `c54438b` to `4a58077`
				Updates `@angular/core` from 22.3.3 to 22.3.4
				""")).containsExactly(
				new Update("@angular/core", "22.3.3", "22.3.4"),
				new Update("org.example.a.long.group.name:and-a-long-artifact-name", "1.0.0", "1.0.1"),
				new Update("node", "c54438b", "4a58077"));
	}

	@Test
	void looksUpWhatAGroupedPrUpdatedOnce() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(GROUPED_RELEASE, MediaType.APPLICATION_JSON));
		// The first visitor gets the list without waiting for the commits
		assertThat(s.service().releases().getFirst().changes()).containsExactly(
				grouped("Update 2 frontend packages", 12), grouped("Update 3 GitHub Actions", 9));
		s.github().verify();
		assertThat(refreshes).hasSize(1);

		s.github().reset();
		s.github().expect(once(), requestTo(COMMITS_URL)).andRespond(withSuccess(COMMITS, MediaType.APPLICATION_JSON));
		runRefreshes();
		Change[] expected = {
				grouped("Update 2 frontend packages", 12,
						new Update("marked", "18.4.1", "18.4.2"), new Update("eslint", "10.16.0", "10.17.0")),
				grouped("Update 3 GitHub Actions", 9)};
		assertThat(s.service().releases().getFirst().changes()).containsExactly(expected);
		s.github().verify();

		// The next refresh knows both PRs already, so it does not ask for the commits (an unexpected call would fail)
		s.github().reset();
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(GROUPED_RELEASE, MediaType.APPLICATION_JSON));
		clock.advance(ChangelogService.TTL);
		s.service().releases();
		runRefreshes();
		assertThat(s.service().releases().getFirst().changes()).containsExactly(expected);
		s.github().verify();
	}

	@Test
	void listsGroupedPrsWithoutDetailsUntilTheirCommitsLoad() {
		Setup s = setUp("");
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(GROUPED_RELEASE, MediaType.APPLICATION_JSON));
		s.github().expect(once(), requestTo(COMMITS_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
		s.service().releases();
		runRefreshes();
		assertThat(s.service().releases().getFirst().changes()).containsExactly(
				grouped("Update 2 frontend packages", 12), grouped("Update 3 GitHub Actions", 9));
		// Not retried on every visit
		assertThat(refreshes).isEmpty();
		s.github().verify();

		s.github().reset();
		s.github().expect(once(), requestTo(URL)).andRespond(withSuccess(GROUPED_RELEASE, MediaType.APPLICATION_JSON));
		s.github().expect(once(), requestTo(COMMITS_URL)).andRespond(withSuccess(COMMITS, MediaType.APPLICATION_JSON));
		clock.advance(ChangelogService.TTL);
		s.service().releases();
		runRefreshes();
		assertThat(s.service().releases().getFirst().changes().getFirst().updates()).hasSize(2);
		s.github().verify();
	}
}
