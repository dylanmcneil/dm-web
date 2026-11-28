package com.dylanmcneil.web.post;

import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;

/** URL slugs from titles: "Hello, Wörld!" becomes "hello-world". */
final class Slugs {

	static final int MAX_LENGTH = 80;

	private Slugs() {
	}

	static String of(String title) {
		String ascii = Normalizer.normalize(title, Normalizer.Form.NFKD).replaceAll("\\p{M}", "");
		String slug = ascii.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		if (slug.length() > MAX_LENGTH) {
			slug = slug.substring(0, MAX_LENGTH).replaceAll("-$", "");
		}
		return slug.isEmpty() ? "post" : slug;
	}

	/** {@link #of} the title, with -2, -3, ... appended until it is not {@code taken}. */
	static String unique(String title, Predicate<String> taken) {
		String base = of(title);
		String slug = base;
		for (int n = 2; taken.test(slug); n++) {
			slug = base + "-" + n;
		}
		return slug;
	}
}
