package com.tracenest.repository;

import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * AlertRepository – Spring Data JPA repository for persisted alert lifecycle state and history.
 */
@Repository
public interface AlertRepository extends JpaRepository<AlertEntity, UUID>, JpaSpecificationExecutor<AlertEntity> {

    Optional<AlertEntity> findFirstByDeduplicationKeyAndStatusInOrderByCreatedAtDesc(
            String deduplicationKey,
            Collection<AlertStatus> statuses
    );

    Optional<AlertEntity> findFirstByDeduplicationKeyAndStatusOrderByResolvedAtDesc(
            String deduplicationKey,
            AlertStatus status
    );

    List<AlertEntity> findByRuleIdAndStatusIn(UUID ruleId, Collection<AlertStatus> statuses);

    List<AlertEntity> findByRuleIdAndStatusOrderByResolvedAtDesc(UUID ruleId, AlertStatus status);

    long countByStatus(AlertStatus status);

    @Query("""
            SELECT COUNT(a) FROM AlertEntity a
            WHERE a.status IN :statuses AND a.severity = :severity
            """)
    long countByStatusInAndSeverity(
            @Param("statuses") Collection<AlertStatus> statuses,
            @Param("severity") AlertSeverity severity
    );
}
