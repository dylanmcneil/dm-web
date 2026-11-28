package com.dylanmcneil.web.post;

import com.dylanmcneil.web.DbText;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** A blog post. Its slug (the URL) is fixed when it is created, so links keep working after edits. */
@Entity
@Table(name = "post")
public class Post {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 100)
	private String slug;

	@Column(nullable = false, length = 200)
	private String title;

	@Column(length = 300)
	private @Nullable String summary;

	@Column(nullable = false, length = 50_000)
	private String body;

	/** Null while the post is a draft. */
	@Column(name = "published_at")
	private @Nullable OffsetDateTime publishedAt;

	@Column(name = "created_at", nullable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected Post() {
	}

	public Post(String slug, String title, @Nullable String summary, String body, boolean published) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		this.slug = slug;
		this.createdAt = now;
		edit(title, summary, body, published, now);
	}

	/** Publishing stamps the first publish time; unpublishing makes it a draft again. */
	public final void edit(String title, @Nullable String summary, String body, boolean published,
			OffsetDateTime now) {
		this.title = DbText.of(title);
		this.summary = DbText.ofNullable(summary);
		this.body = DbText.of(body);
		this.updatedAt = now;
		if (!published) {
			this.publishedAt = null;
		} else if (this.publishedAt == null) {
			this.publishedAt = now;
		}
	}

	public Long getId() {
		return id;
	}

	public String getSlug() {
		return slug;
	}

	public String getTitle() {
		return title;
	}

	public @Nullable String getSummary() {
		return summary;
	}

	public String getBody() {
		return body;
	}

	public @Nullable OffsetDateTime getPublishedAt() {
		return publishedAt;
	}

	public boolean isPublished() {
		return publishedAt != null;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}
}
