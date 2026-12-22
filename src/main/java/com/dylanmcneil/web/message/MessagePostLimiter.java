package com.dylanmcneil.web.message;

import com.dylanmcneil.web.security.FixedWindowLimiter;
import com.dylanmcneil.web.security.LimiterStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Stops the guestbook being flooded: at most {@link #MAX_POSTS} posts per {@link #WINDOW} from one client, and
 * {@link #MAX_TOTAL_POSTS} from everyone together. The total bounds a flood spread over many addresses (or spoofed
 * ones, if a request reaches the app without passing the edge proxy), at the cost of briefly closing the guestbook
 * to everyone during one. The counts are kept in the database, so restarting the app does not reset them.
 */
@Component
public class MessagePostLimiter {

	static final int MAX_POSTS = 5;
	static final int MAX_TOTAL_POSTS = 60;
	static final Duration WINDOW = Duration.ofMinutes(10);

	/** The key all posts are also counted under. Not a valid IP address, so no client can share it. */
	private static final String EVERYONE = "*";

	private final FixedWindowLimiter posts;
	private final FixedWindowLimiter allPosts;

	@Autowired
	public MessagePostLimiter(LimiterStore store) {
		this(Clock.systemUTC(), store);
	}

	MessagePostLimiter(Clock clock) {
		this(clock, LimiterStore.inMemory());
	}

	MessagePostLimiter(Clock clock, LimiterStore store) {
		this.posts = new FixedWindowLimiter("guestbook", MAX_POSTS, WINDOW, clock, store);
		this.allPosts = new FixedWindowLimiter("guestbook-all", MAX_TOTAL_POSTS, WINDOW, clock, store);
	}

	/** How long the client must still wait, or {@link Duration#ZERO} if it may post now. */
	public Duration retryAfter(String client) {
		Duration own = posts.retryAfter(client);
		Duration everyone = allPosts.retryAfter(EVERYONE);
		return own.compareTo(everyone) >= 0 ? own : everyone;
	}

	public void record(String client) {
		posts.record(client);
		allPosts.record(EVERYONE);
	}
}
