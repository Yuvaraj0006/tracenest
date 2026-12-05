package com.tracenest.repository;

import com.tracenest.entity.AnomalyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * AnomalyRepository – Spring Data JPA repository for AnomalyEntity supporting
 * deduplicated incident lookups, dynamic filtering, and SQL-level summary counts.
 */
@Repository
public interface AnomalyRepository extends JpaRepository<AnomalyEntity, UUID>, JpaSpecificationExecutor<AnomalyEntity> {

    /**
     * Retrieve anomalies detected within a bounded time window ordered chronologically.
     */
    List<AnomalyEntity> findByDetectedAtBetweenOrderByDetectedAtAsc(Instant startInclusive, Instant endInclusive);

    /**
     * Find an existing anomaly alert by its deterministic deduplication key.
     */
    Optional<AnomalyEntity> findByDeduplicationKey(String deduplicationKey);

    /**
     * Aggregate anomaly counts grouped by severity in the database.
     */
    @Query("SELECT a.severity, COUNT(a) FROM AnomalyEntity a GROUP BY a.severity")
    List<Object[]> countGroupedBySeverity();

    /**
     * Aggregate anomaly counts grouped by anomaly type in the database.
     */
    @Query("SELECT a.anomalyType, COUNT(a) FROM AnomalyEntity a GROUP BY a.anomalyType")
    List<Object[]> countGroupedByType();

    /**
     * Aggregate anomaly counts grouped by service name in the database.
     */
    @Query("SELECT a.serviceName, COUNT(a) FROM AnomalyEntity a GROUP BY a.serviceName ORDER BY COUNT(a) DESC, a.serviceName ASC")
    List<Object[]> countGroupedByServiceName();

    /**
     * Retrieve the timestamp of the most recently detected anomaly.
     */
    @Query("SELECT MAX(a.detectedAt) FROM AnomalyEntity a")
    Instant findLatestDetectedAt();
}
