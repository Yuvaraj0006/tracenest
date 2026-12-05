package com.tracenest.repository;

import com.tracenest.entity.AlertRuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * AlertRuleRepository – Spring Data JPA repository for AlertRuleEntity.
 */
@Repository
public interface AlertRuleRepository extends JpaRepository<AlertRuleEntity, UUID> {

    List<AlertRuleEntity> findAllByOrderByCreatedAtDesc();

    List<AlertRuleEntity> findByEnabledTrue();

    boolean existsByRuleNameIgnoreCase(String ruleName);

    boolean existsByRuleNameIgnoreCaseAndIdNot(String ruleName, UUID id);

    long countByEnabledTrue();
}
