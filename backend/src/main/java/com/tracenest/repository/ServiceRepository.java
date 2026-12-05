package com.tracenest.repository;

import com.tracenest.entity.ServiceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * ServiceRepository – Spring Data JPA repository for ServiceEntity.
 */
@Repository
public interface ServiceRepository extends JpaRepository<ServiceEntity, UUID> {

    /**
     * Find a registered service by its unique service name.
     */
    Optional<ServiceEntity> findByServiceName(String serviceName);

    /**
     * Check if a service with the given name already exists.
     */
    boolean existsByServiceName(String serviceName);

    /**
     * Find all services matching a specific status (e.g. ACTIVE, INACTIVE, DEGRADED).
     */
    List<ServiceEntity> findByServiceStatus(String serviceStatus);

    /**
     * Find all registered services flagged as synthetic demo services.
     */
    List<ServiceEntity> findByDemoTrue();

    /**
     * Count registered services flagged as synthetic demo services.
     */
    long countByDemoTrue();

    /**
     * Bulk-delete only services marked {@code demo=true}; child {@code health_check_records}
     * are removed automatically via the database {@code ON DELETE CASCADE} foreign key.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM ServiceEntity s WHERE s.demo = true")
    int deleteDemoServices();
}
