package com.tracenest.alert.service;

import com.tracenest.alert.dto.AlertResponse;
import com.tracenest.alert.dto.AlertSummaryResponse;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AlertRuleRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * AlertManagementService – Querying, acknowledging, resolving, and summarizing operational alerts.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlertManagementService {

    private static final String DEFAULT_ACTOR = "operator";

    private final AlertRepository alertRepository;
    private final AlertRuleRepository alertRuleRepository;
    private final NotificationService notificationService;

    public Page<AlertResponse> getAlerts(
            AlertStatus status,
            AlertSeverity severity,
            String serviceName,
            Pageable pageable
    ) {
        Specification<AlertEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (severity != null) {
                predicates.add(cb.equal(root.get("severity"), severity));
            }
            if (serviceName != null && !serviceName.isBlank()) {
                predicates.add(cb.equal(cb.lower(root.get("serviceName")), serviceName.trim().toLowerCase()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return alertRepository.findAll(spec, pageable).map(AlertResponse::fromEntity);
    }

    public AlertResponse getAlertById(UUID id) {
        return alertRepository.findById(id)
                .map(AlertResponse::fromEntity)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert with ID '%s' not found".formatted(id)
                ));
    }

    @Transactional
    public AlertResponse acknowledgeAlert(UUID id, String actor) {
        AlertEntity entity = alertRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert with ID '%s' not found".formatted(id)
                ));

        if (entity.getStatus() == AlertStatus.RESOLVED) {
            throw new IllegalArgumentException("Resolved alerts cannot be acknowledged");
        }
        if (entity.getStatus() == AlertStatus.ACKNOWLEDGED) {
            return AlertResponse.fromEntity(entity);
        }

        Instant now = Instant.now();
        String effectiveActor = (actor != null && !actor.isBlank()) ? actor.trim() : DEFAULT_ACTOR;

        entity.setStatus(AlertStatus.ACKNOWLEDGED);
        entity.setAcknowledgedAt(now);
        entity.setAcknowledgedBy(effectiveActor);
        entity.setUpdatedAt(now);

        AlertEntity saved = alertRepository.save(entity);
        log.info("Alert {} acknowledged by {}", saved.getId(), effectiveActor);
        return AlertResponse.fromEntity(saved);
    }

    @Transactional
    public AlertResponse resolveAlert(UUID id, String note) {
        AlertEntity entity = alertRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert with ID '%s' not found".formatted(id)
                ));

        if (entity.getStatus() == AlertStatus.RESOLVED) {
            return AlertResponse.fromEntity(entity);
        }

        Instant now = Instant.now();
        entity.setStatus(AlertStatus.RESOLVED);
        entity.setResolvedAt(now);
        entity.setUpdatedAt(now);
        entity.setResolutionNote(
                note != null && !note.isBlank()
                        ? note.trim()
                        : "Manually resolved by operator"
        );

        AlertEntity saved = alertRepository.save(entity);
        notificationService.notifyAlertResolved(saved);
        log.info("Alert {} resolved manually", saved.getId());
        return AlertResponse.fromEntity(saved);
    }

    public AlertSummaryResponse getSummary() {
        long activeCount = alertRepository.countByStatus(AlertStatus.ACTIVE);
        long acknowledgedCount = alertRepository.countByStatus(AlertStatus.ACKNOWLEDGED);
        long resolvedCount = alertRepository.countByStatus(AlertStatus.RESOLVED);
        long totalAlerts = activeCount + acknowledgedCount + resolvedCount;

        List<AlertStatus> openStates = List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED);
        long criticalOpen = alertRepository.countByStatusInAndSeverity(openStates, AlertSeverity.CRITICAL);
        long highOpen = alertRepository.countByStatusInAndSeverity(openStates, AlertSeverity.HIGH);

        long unreadNotifications = notificationService.countUnreadNotifications();
        long enabledRules = alertRuleRepository.countByEnabledTrue();

        return new AlertSummaryResponse(
                totalAlerts,
                activeCount,
                acknowledgedCount,
                resolvedCount,
                criticalOpen,
                highOpen,
                unreadNotifications,
                enabledRules,
                Instant.now()
        );
    }
}
