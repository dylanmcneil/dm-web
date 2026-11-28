package com.dylanmcneil.web;

import org.jspecify.annotations.Nullable;

/**
 * Text as the database can store it. Postgres {@code text} and {@code varchar} cannot hold the NUL character
 * (U+0000), so saving a string with one fails ("invalid byte sequence for encoding UTF8: 0x00") and the request is
 * a 500. H2, which the tests used to run on, stores it fine. A NUL is never meaningful in a post or a guestbook
 * message (it arrives with pasted text, or from someone probing), so it is dropped.
 */
public final class DbText {

	private DbText() {
	}

	/** {@code text} without any NUL characters. */
	public static String of(String text) {
		return text.indexOf('\0') < 0 ? text : text.replace("\0", "");
	}

	/** As {@link #of(String)}, passing null through. */
	public static @Nullable String ofNullable(@Nullable String text) {
		return text == null ? null : of(text);
	}
}
