package com.tracenest.repository;

import com.tracenest.analysis.model.GlobalSpanErrorAggregate;
import com.tracenest.analysis.model.ServiceSpanAggregate;
import com.tracenest.entity.SpanEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * SpanRepository – Spring Data JPA repository for SpanEntity.
 */
@Repository
public interface SpanRepository extends JpaRepository<SpanEntity, UUID> {

    /**
     * Find all spans belonging to a given trace identifier.
     */
    List<SpanEntity> findByTraceId(String traceId);

    /**
     * Find all spans for a trace sorted chronologically by start time.
     */
    List<SpanEntity> findByTraceIdOrderByStartTimeAsc(String traceId);

    /**
     * Find a single span by its unique span identifier.
     */
    Optional<SpanEntity> findBySpanId(String spanId);

    /**
     * Check whether a span already exists for the given (traceId, spanId) pair.
     */
    boolean existsByTraceIdAndSpanId(String traceId, String spanId);

    /**
     * Delete all spans flagged as demo telemetry.
     */
    long deleteByDemoTrue();

    /**
     * Delete all spans belonging to any of the provided trace IDs.
     */
    long deleteByTraceIdIn(Collection<String> traceIds);

    /**
     * Find all spans executed within a specific microservice.
     */
    List<SpanEntity> findByServiceName(String serviceName);

    /**
     * Retrieve spans starting within a bounded time window ordered chronologically.
     */
    List<SpanEntity> findByStartTimeBetweenOrderByStartTimeAsc(Instant startInclusive, Instant endInclusive);

    /**
     * Check quickly whether any span started strictly after the specified timestamp.
     */
    boolean existsByStartTimeAfter(Instant timestamp);

    /**
     * Find paginated spans with associated trace eagerly loaded to avoid N+1 queries.
     */
    @EntityGraph(attributePaths = "trace")
    Page<SpanEntity> findAllBy(Pageable pageable);

    /**
     * Find paginated spans whose duration meets or exceeds a threshold.
     */
    @EntityGraph(attributePaths = "trace")
    Page<SpanEntity> findByDurationMsGreaterThanEqual(Long minDurationMs, Pageable pageable);

    /**
     * Aggregate total spans and error spans globally using database-side aggregation.
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.GlobalSpanErrorAggregate(
            COUNT(s),
            COALESCE(SUM(CASE WHEN UPPER(s.status) = 'ERROR'
                OR (s.status IS NULL AND s.parentSpanId IS NULL AND t.statusCode >= 400)
                THEN 1L ELSE 0L END), 0L)
        )
        FROM SpanEntity s LEFT JOIN s.trace t
        """)
    GlobalSpanErrorAggregate getGlobalSpanErrorSummary();

    /**
     * Aggregate total spans and error spans grouped by microservice.
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.ServiceSpanAggregate(
            s.serviceName,
            COUNT(s),
            COALESCE(SUM(CASE WHEN UPPER(s.status) = 'ERROR'
                OR (s.status IS NULL AND s.parentSpanId IS NULL AND t.statusCode >= 400)
                THEN 1L ELSE 0L END), 0L)
        )
        FROM SpanEntity s LEFT JOIN s.trace t
        GROUP BY s.serviceName
        """)
    List<ServiceSpanAggregate> aggregateSpanErrorsByService();

    /**
     * Retrieve paginated error spans ordered according to the supplied Pageable.
     */
    @EntityGraph(attributePaths = "trace")
    @Query("""
        SELECT s
        FROM SpanEntity s LEFT JOIN s.trace t
        WHERE UPPER(s.status) = 'ERROR'
           OR (s.status IS NULL AND s.parentSpanId IS NULL AND t.statusCode >= 400)
        """)
    Page<SpanEntity> findErrorSpans(Pageable pageable);
}
