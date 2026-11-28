package com.dylanmcneil.web.changelog;

import com.dylanmcneil.web.changelog.ChangelogService.Release;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ChangelogController {

	private final ChangelogService changelog;

	public ChangelogController(ChangelogService changelog) {
		this.changelog = changelog;
	}

	/** Public: the changelog page, from the GitHub releases. */
	@GetMapping("/api/changelog")
	public List<Release> list() {
		return changelog.releases();
	}
}
