package com.tracenest.repository;

import com.tracenest.analysis.model.GlobalTraceErrorAggregate;
import com.tracenest.analysis.model.ServiceTraceAggregate;
import com.tracenest.entity.TraceEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * TraceRepository – Spring Data JPA repository for TraceEntity.
 */
@Repository
public interface TraceRepository extends JpaRepository<TraceEntity, UUID>, JpaSpecificationExecutor<TraceEntity> {

    /**
     * Find a trace by its distributed trace identifier.
     */
    Optional<TraceEntity> findByTraceId(String traceId);

    /**
     * Find all traces recorded for a specific microservice.
     */
    List<TraceEntity> findByServiceName(String serviceName);

    /**
     * Find traces filtered by HTTP response status code.
     */
    List<TraceEntity> findByStatusCode(Integer statusCode);

    /**
     * Find traces for a microservice with a specific status code (e.g. error investigation).
     */
    List<TraceEntity> findByServiceNameAndStatusCode(String serviceName, Integer statusCode);

    /**
     * Find paginated failed HTTP traces (status code >= threshold, e.g. 400).
     */
    Page<TraceEntity> findByStatusCodeGreaterThanEqual(Integer minStatusCode, Pageable pageable);

    /**
     * Retrieve traces observed within a bounded time window ordered chronologically.
     */
    List<TraceEntity> findByTimestampBetweenOrderByTimestampAsc(Instant startInclusive, Instant endInclusive);

    /**
     * Check quickly whether any trace arrived strictly after the specified timestamp.
     */
    boolean existsByTimestampAfter(Instant timestamp);

    /**
     * Aggregate performance and error metrics in PostgreSQL for a specified set of service names.
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.ServiceTraceAggregate(
            t.serviceName,
            COUNT(t),
            COALESCE(AVG(CAST(t.durationMs AS double)), 0.0),
            MIN(t.durationMs),
            MAX(t.durationMs),
            COALESCE(SUM(CASE WHEN t.statusCode >= 400 THEN 1L ELSE 0L END), 0L)
        )
        FROM TraceEntity t
        WHERE t.serviceName IN :serviceNames
        GROUP BY t.serviceName
        """)
    List<ServiceTraceAggregate> aggregateServicePerformance(@Param("serviceNames") Collection<String> serviceNames);

    /**
     * Aggregate performance and error metrics across all observed services.
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.ServiceTraceAggregate(
            t.serviceName,
            COUNT(t),
            COALESCE(AVG(CAST(t.durationMs AS double)), 0.0),
            MIN(t.durationMs),
            MAX(t.durationMs),
            COALESCE(SUM(CASE WHEN t.statusCode >= 400 THEN 1L ELSE 0L END), 0L)
        )
        FROM TraceEntity t
        GROUP BY t.serviceName
        ORDER BY COALESCE(SUM(CASE WHEN t.statusCode >= 400 THEN 1L ELSE 0L END), 0L) DESC, t.serviceName ASC
        """)
    List<ServiceTraceAggregate> aggregateAllServiceTraceStats();

    /**
     * Aggregate global count of total traces and failed HTTP traces (status >= 400).
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.GlobalTraceErrorAggregate(
            COUNT(t),
            COALESCE(SUM(CASE WHEN t.statusCode >= 400 THEN 1L ELSE 0L END), 0L)
        )
        FROM TraceEntity t
        """)
    GlobalTraceErrorAggregate getGlobalTraceErrorSummary();

    /**
     * Aggregate latency and HTTP error counts per service within the recent evaluation window.
     */
    @Query("""
        SELECT new com.tracenest.analysis.model.ServiceTraceAggregate(
            t.serviceName,
            COUNT(t),
            COALESCE(AVG(CAST(t.durationMs AS double)), 0.0),
            MIN(t.durationMs),
            MAX(t.durationMs),
            COALESCE(SUM(CASE WHEN t.statusCode >= 400 THEN 1L ELSE 0L END), 0L)
        )
        FROM TraceEntity t
        WHERE t.timestamp >= :since
        GROUP BY t.serviceName
        """)
    List<ServiceTraceAggregate> aggregateServiceTraceStatsSince(@Param("since") Instant since);

    /**
     * Global average request latency (ms) across all stored traces.
     */
    @Query("SELECT COALESCE(AVG(CAST(t.durationMs AS double)), 0.0) FROM TraceEntity t")
    double getGlobalAverageDurationMs();

    /**
     * Fetch the most recent traces ordered newest-first for latency trend charts.
     */
    List<TraceEntity> findTop25ByOrderByTimestampDesc();

    /**
     * Retrieve all demo-marked traces for selective demo data cleanup.
     */
    List<TraceEntity> findByDemoTrue();

    /**
     * Count persisted demo traces.
     */
    long countByDemoTrue();

    /**
     * Delete all traces marked as demo data.
     */
    void deleteByDemoTrue();
}
