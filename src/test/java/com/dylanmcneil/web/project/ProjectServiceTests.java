package com.dylanmcneil.web.project;

import com.dylanmcneil.web.project.ProjectService.Project;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ProjectServiceTests {

	private static final String URL = "https://api.github.test/users/octo/repos?sort=pushed&per_page=30";

	private static final String REPOS = """
			[
				{"name": "site", "description": "My site", "html_url": "https://github.com/octo/site",
					"language": "Java", "stargazers_count": 3, "pushed_at": "2026-11-25T10:00:00Z",
					"fork": false, "archived": false, "watchers": 3},
				{"name": "forked", "html_url": "https://github.com/octo/forked", "stargazers_count": 0,
					"fork": true, "archived": false},
				{"name": "old", "html_url": "https://github.com/octo/old", "stargazers_count": 0,
					"fork": false, "archived": true},
				{"name": "tool", "description": null, "html_url": "https://github.com/octo/tool", "language": null,
					"stargazers_count": 0, "pushed_at": null, "fork": false, "archived": false}
			]""";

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
	private MockRestServiceServer github;
	private ProjectService service;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl("https://api.github.test");
		github = MockRestServiceServer.bindTo(builder).build();
		service = new ProjectService(builder, "octo", "", clock);
	}

	@Test
	void listsOriginalActiveReposInOrder() {
		github.expect(once(), requestTo(URL))
				.andExpect(header("User-Agent", "dylanmcneil-web"))
				.andExpect(headerDoesNotExist("Authorization"))
				.andRespond(withSuccess(REPOS, MediaType.APPLICATION_JSON));

		List<Project> projects = service.projects();

		assertThat(projects).extracting(Project::name).containsExactly("site", "tool");
		Project site = projects.getFirst();
		assertThat(site.url()).isEqualTo("https://github.com/octo/site");
		assertThat(site.language()).isEqualTo("Java");
		assertThat(site.stars()).isEqualTo(3);
		assertThat(site.pushedAt()).isNotNull();
		github.verify();
	}

	@Test
	void sendsTheTokenWhenSetSoTheSharedIpRateLimitDoesNotApply() {
		RestClient.Builder builder = RestClient.builder().baseUrl("https://api.github.test");
		MockRestServiceServer authed = MockRestServiceServer.bindTo(builder).build();
		authed.expect(once(), requestTo(URL))
				.andExpect(header("Authorization", "Bearer secret"))
				.andRespond(withSuccess(REPOS, MediaType.APPLICATION_JSON));
		assertThat(new ProjectService(builder, "octo", " secret ", clock).projects()).hasSize(2);
		authed.verify();
	}

	@Test
	void cachesForAnHour() {
		github.expect(once(), requestTo(URL)).andRespond(withSuccess(REPOS, MediaType.APPLICATION_JSON));
		service.projects();
		clock.advance(ProjectService.TTL.minusMinutes(1));
		assertThat(service.projects()).hasSize(2);
		github.verify();

		github.reset();
		github.expect(once(), requestTo(URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
		clock.advance(Duration.ofMinutes(1));
		assertThat(service.projects()).isEmpty();
		github.verify();
	}

	@Test
	void servesTheLastGoodListWhenGitHubFails() {
		github.expect(once(), requestTo(URL)).andRespond(withSuccess(REPOS, MediaType.APPLICATION_JSON));
		service.projects();

		github.reset();
		github.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
		clock.advance(ProjectService.TTL);
		assertThat(service.projects()).extracting(Project::name).containsExactly("site", "tool");
		// The failure is cached too, so GitHub is not asked again on the next visit
		assertThat(service.projects()).hasSize(2);
		github.verify();
	}

	@Test
	void emptyWhenGitHubFailsFirstTime() {
		github.expect(once(), requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
		assertThat(service.projects()).isEmpty();
	}
}
