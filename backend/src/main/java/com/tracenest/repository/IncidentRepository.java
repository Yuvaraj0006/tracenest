package com.tracenest.repository;

import com.tracenest.entity.IncidentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * IncidentRepository – Spring Data JPA repository for persisted RCA incidents.
 */
@Repository
public interface IncidentRepository extends JpaRepository<IncidentEntity, UUID>, JpaSpecificationExecutor<IncidentEntity> {

    /**
     * Find an existing incident using its deterministic correlation/grouping key.
     */
    Optional<IncidentEntity> findByIncidentKey(String incidentKey);

    /**
     * Find an incident originally created for the given primary anomaly ID.
     */
    Optional<IncidentEntity> findByPrimaryAnomalyId(UUID primaryAnomalyId);
}
