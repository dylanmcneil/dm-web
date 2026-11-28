package com.dylanmcneil.web.message;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;

public interface MessageRepository extends JpaRepository<Message, Long> {

	/** The newest page. Ids grow with each post, so ordering by id is ordering by age. */
	List<Message> findByOrderByIdDesc(Limit limit);

	/** The page after the message with id {@code before} (keyset paging). */
	List<Message> findByIdLessThanOrderByIdDesc(long before, Limit limit);

	/**
	 * Messages whose author or body contains {@code q}, ignoring case. {@code locate} rather than {@code like}, so
	 * {@code %} and {@code _} in the search are plain text, not wildcards.
	 */
	@Query("""
			select m from Message m
			where locate(lower(:q), lower(m.author)) > 0
			or locate(lower(:q), lower(m.body)) > 0
			order by m.id desc""")
	List<Message> search(@Param("q") String q, Limit limit);

	long countByCreatedAtAfter(OffsetDateTime since);
}
