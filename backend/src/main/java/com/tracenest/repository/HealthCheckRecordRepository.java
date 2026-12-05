package com.tracenest.repository;

import com.tracenest.entity.HealthCheckRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/**
 * HealthCheckRecordRepository – Queries and cleans up persisted service health probe history.
 */
@Repository
public interface HealthCheckRecordRepository
        extends JpaRepository<HealthCheckRecordEntity, UUID>, JpaSpecificationExecutor<HealthCheckRecordEntity> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM HealthCheckRecordEntity r WHERE r.checkedAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);

    long countByServiceIdIn(Collection<UUID> serviceIds);
}
