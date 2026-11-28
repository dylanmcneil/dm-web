package com.dylanmcneil.web.monitoring;

import com.dylanmcneil.web.monitoring.VisitorController.Count;
import com.dylanmcneil.web.monitoring.VisitorController.Journey;
import com.dylanmcneil.web.monitoring.VisitorController.Visitor;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

public interface AccessLogRepository extends JpaRepository<AccessLogEntry, Long> {

	/**
	 * Requests newest first, keyset paged by id ({@code before}); an empty {@code ip} or {@code path} matches all.
	 * Ids grow with time, so ordering by id is ordering by age. {@code path} is plain text matched anywhere in the
	 * path, ignoring case ({@code locate}, so {@code %} and {@code _} are not wildcards).
	 * <p>
	 * Empty rather than null: Postgres cannot tell the type of a null parameter in {@code :p is null}, and fails
	 * with "could not determine data type of parameter" (H2 does not mind, so only the tests on Postgres catch this).
	 */
	@Query("""
			select a from AccessLogEntry a
			where a.id < :before
			and (:ip = '' or a.clientIp = :ip)
			and (:path = '' or locate(lower(:path), lower(a.path)) > 0)
			order by a.id desc""")
	List<AccessLogEntry> search(@Param("before") long before, @Param("ip") String ip, @Param("path") String path,
			Limit limit);

	long countByAtAfter(OffsetDateTime since);

	@Query("select count(distinct a.clientIp) from AccessLogEntry a where a.at > :since")
	long countVisitorsSince(@Param("since") OffsetDateTime since);

	/** The busiest client IPs since {@code since}, with when they were first and last seen. */
	@Query("""
			select new com.dylanmcneil.web.monitoring.VisitorController$Visitor(
				a.clientIp, max(a.country), count(a), min(a.at), max(a.at), max(a.username), max(a.userAgent))
			from AccessLogEntry a where a.at > :since
			group by a.clientIp order by count(a) desc, max(a.at) desc""")
	List<Visitor> visitors(@Param("since") OffsetDateTime since, Limit limit);

	@Query("""
			select new com.dylanmcneil.web.monitoring.VisitorController$Count(a.path, count(a))
			from AccessLogEntry a where a.at > :since
			group by a.path order by count(a) desc, a.path""")
	List<Count> topPaths(@Param("since") OffsetDateTime since, Limit limit);

	@Query("""
			select new com.dylanmcneil.web.monitoring.VisitorController$Count(a.referer, count(a))
			from AccessLogEntry a where a.at > :since and a.referer is not null
			group by a.referer order by count(a) desc, a.referer""")
	List<Count> topReferers(@Param("since") OffsetDateTime since, Limit limit);

	/** Countries by number of distinct visitors (IPs). */
	@Query("""
			select new com.dylanmcneil.web.monitoring.VisitorController$Count(a.country, count(distinct a.clientIp))
			from AccessLogEntry a where a.at > :since and a.country is not null
			group by a.country order by count(distinct a.clientIp) desc, a.country""")
	List<Count> topCountries(@Param("since") OffsetDateTime since, Limit limit);

	/**
	 * Visits active since {@code since}, latest first. Pages are page loads ({@code GET} of anything outside
	 * {@code /api}) and page changes in the app ({@code VIEW}). A client that keeps no cookies, as most bots, starts a
	 * new visit with every request, so visits of a single request are left out.
	 */
	@Query("""
			select new com.dylanmcneil.web.monitoring.VisitorController$Journey(
				a.visitId, max(a.clientIp), max(a.country), count(a),
				sum(case when a.method = 'VIEW' or (a.method = 'GET' and a.path not like '/api/%') then 1 else 0 end),
				min(a.at), max(a.at), max(a.username), max(a.userAgent))
			from AccessLogEntry a where a.at > :since and a.visitId is not null
			group by a.visitId having count(a) > 1
			order by max(a.at) desc""")
	List<Journey> journeys(@Param("since") OffsetDateTime since, Limit limit);

	/** One visit's requests, newest first. */
	List<AccessLogEntry> findByVisitIdOrderByIdDesc(String visitId, Limit limit);

	@Modifying
	@Transactional
	@Query("delete from AccessLogEntry a where a.at < :cutoff")
	int deleteOlderThan(@Param("cutoff") OffsetDateTime cutoff);
}
