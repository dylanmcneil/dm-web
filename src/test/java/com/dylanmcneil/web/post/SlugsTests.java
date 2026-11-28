package com.dylanmcneil.web.post;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SlugsTests {

	@Test
	void lowercasesAndHyphenates() {
		assertThat(Slugs.of("  Hello, Wörld! Spring Boot 4.2  ")).isEqualTo("hello-world-spring-boot-4-2");
	}

	@Test
	void fallsBackWhenNothingIsLeft() {
		assertThat(Slugs.of("!!! ???")).isEqualTo("post");
	}

	@Test
	void capsTheLengthWithoutATrailingHyphen() {
		String slug = Slugs.of("a".repeat(79) + " bcd");
		assertThat(slug).hasSizeLessThanOrEqualTo(Slugs.MAX_LENGTH).doesNotEndWith("-");
	}

	@Test
	void numbersDuplicates() {
		Set<String> taken = Set.of("my-post", "my-post-2");
		assertThat(Slugs.unique("My post", taken::contains)).isEqualTo("my-post-3");
		assertThat(Slugs.unique("Other", taken::contains)).isEqualTo("other");
	}
}
