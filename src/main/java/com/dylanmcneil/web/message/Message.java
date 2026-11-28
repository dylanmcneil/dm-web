package com.dylanmcneil.web.message;

import com.dylanmcneil.web.DbText;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "message")
public class Message {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 80)
	private String author;

	@Column(nullable = false, length = 500)
	private String body;

	@Column(name = "created_at", nullable = false)
	private OffsetDateTime createdAt;

	protected Message() {
	}

	public Message(String author, String body) {
		this.author = DbText.of(author);
		this.body = DbText.of(body);
		this.createdAt = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	public Long getId() {
		return id;
	}

	public String getAuthor() {
		return author;
	}

	public String getBody() {
		return body;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}
}
