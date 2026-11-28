package com.dylanmcneil.web.post;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PostRepository extends JpaRepository<Post, Long> {

	List<Post> findByPublishedAtIsNotNullOrderByPublishedAtDesc();

	/** Drafts first, then newest. */
	List<Post> findAllByOrderByPublishedAtDescIdDesc();

	Optional<Post> findBySlug(String slug);

	boolean existsBySlug(String slug);

	long countByPublishedAtIsNotNull();

	long countByPublishedAtIsNull();
}
