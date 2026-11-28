package com.dylanmcneil.web;

import com.dylanmcneil.web.post.Post;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DbTextTests {

	@Test
	void dropsNulCharactersAndKeepsEverythingElse() {
		assertThat(DbText.of("a\u0000b\u0000")).isEqualTo("ab");
		assertThat(DbText.of("tab\tnew\nline 😀")).isEqualTo("tab\tnew\nline 😀");
		assertThat(DbText.ofNullable(null)).isNull();
		assertThat(DbText.ofNullable("x\u0000")).isEqualTo("x");
	}

	@Test
	void postsAreSavedWithoutNulCharacters() {
		Post post = new Post("nul", "Ti\u0000tle", "Sum\u0000mary", "Bo\u0000dy", true);

		assertThat(post.getTitle()).isEqualTo("Title");
		assertThat(post.getSummary()).isEqualTo("Summary");
		assertThat(post.getBody()).isEqualTo("Body");
	}
}
