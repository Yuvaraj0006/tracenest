package com.tracenest.alert.service;

import com.tracenest.alert.dto.AlertRuleCreateRequest;
import com.tracenest.alert.dto.AlertRuleResponse;
import com.tracenest.alert.dto.AlertRuleUpdateRequest;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.AlertRuleEntity;
import com.tracenest.exception.DuplicateResourceException;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AlertRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * AlertRuleService – CRUD lifecycle and configuration validation for TraceNest alert rules.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlertRuleService {

    private static final int DEFAULT_INTERVAL_SECONDS = 60;
    private static final int DEFAULT_COOLDOWN_SECONDS = 300;
    private static final double MAX_ERROR_RATE_PERCENT = 100.0;

    private final AlertRuleRepository alertRuleRepository;
    private final AlertRepository alertRepository;

    @Transactional
    public AlertRuleResponse createRule(AlertRuleCreateRequest request) {
        String normalizedName = request.ruleName().trim();
        if (alertRuleRepository.existsByRuleNameIgnoreCase(normalizedName)) {
            throw new DuplicateResourceException(
                    "Alert rule with name '%s' already exists".formatted(normalizedName)
            );
        }

        double validatedThreshold = resolveValidatedThreshold(request.conditionType(), request.thresholdValue());
        int interval = validateInterval(request.evaluationIntervalSeconds());
        int cooldown = validateCooldown(request.cooldownSeconds());
        String targetService = normalizeTargetService(request.targetServiceName());

        AlertRuleEntity entity = AlertRuleEntity.builder()
                .ruleName(normalizedName)
                .description(request.description() != null ? request.description().trim() : null)
                .conditionType(request.conditionType())
                .targetServiceName(targetService)
                .thresholdValue(validatedThreshold)
                .evaluationIntervalSeconds(interval)
                .cooldownSeconds(cooldown)
                .severity(request.severity())
                .enabled(request.enabled() == null || request.enabled())
                .build();

        AlertRuleEntity saved = alertRuleRepository.save(entity);
        log.info("Created alert rule '{}' (condition={}, severity={})",
                saved.getRuleName(), saved.getConditionType(), saved.getSeverity());
        return AlertRuleResponse.fromEntity(saved);
    }

    public List<AlertRuleResponse> getAllRules() {
        return alertRuleRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(AlertRuleResponse::fromEntity)
                .toList();
    }

    public AlertRuleResponse getRuleById(UUID id) {
        return alertRuleRepository.findById(id)
                .map(AlertRuleResponse::fromEntity)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert rule with ID '%s' not found".formatted(id)
                ));
    }

    @Transactional
    public AlertRuleResponse updateRule(UUID id, AlertRuleUpdateRequest request) {
        AlertRuleEntity entity = alertRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert rule with ID '%s' not found".formatted(id)
                ));

        String normalizedName = request.ruleName().trim();
        if (alertRuleRepository.existsByRuleNameIgnoreCaseAndIdNot(normalizedName, id)) {
            throw new DuplicateResourceException(
                    "Alert rule with name '%s' already exists".formatted(normalizedName)
            );
        }

        double validatedThreshold = resolveValidatedThreshold(request.conditionType(), request.thresholdValue());
        int interval = validateInterval(request.evaluationIntervalSeconds());
        int cooldown = validateCooldown(request.cooldownSeconds());

        entity.setRuleName(normalizedName);
        entity.setDescription(request.description() != null ? request.description().trim() : null);
        entity.setConditionType(request.conditionType());
        entity.setTargetServiceName(normalizeTargetService(request.targetServiceName()));
        entity.setThresholdValue(validatedThreshold);
        entity.setEvaluationIntervalSeconds(interval);
        entity.setCooldownSeconds(cooldown);
        entity.setSeverity(request.severity());
        if (request.enabled() != null) {
            entity.setEnabled(request.enabled());
        }

        AlertRuleEntity saved = alertRuleRepository.save(entity);
        log.info("Updated alert rule '{}' (enabled={})", saved.getRuleName(), saved.isEnabled());
        return AlertRuleResponse.fromEntity(saved);
    }

    @Transactional
    public AlertRuleResponse toggleRule(UUID id, boolean enabled) {
        AlertRuleEntity entity = alertRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert rule with ID '%s' not found".formatted(id)
                ));
        if (entity.isEnabled() != enabled) {
            entity.setEnabled(enabled);
            entity = alertRuleRepository.save(entity);
        }
        return AlertRuleResponse.fromEntity(entity);
    }

    @Transactional
    public void deleteRule(UUID id) {
        AlertRuleEntity rule = alertRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Alert rule with ID '%s' not found".formatted(id)
                ));

        List<AlertEntity> openAlerts = alertRepository.findByRuleIdAndStatusIn(
                id, List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED)
        );
        if (!openAlerts.isEmpty()) {
            Instant now = Instant.now();
            for (AlertEntity alert : openAlerts) {
                alert.setStatus(AlertStatus.RESOLVED);
                alert.setResolvedAt(now);
                alert.setUpdatedAt(now);
                alert.setResolutionNote("Alert rule deleted");
            }
            alertRepository.saveAll(openAlerts);
        }

        alertRuleRepository.delete(rule);
        log.info("Deleted alert rule '{}'", rule.getRuleName());
    }

    private double resolveValidatedThreshold(AlertConditionType conditionType, Double rawThreshold) {
        if (rawThreshold != null && (Double.isNaN(rawThreshold) || Double.isInfinite(rawThreshold))) {
            throw new IllegalArgumentException("Threshold value must be a finite number");
        }

        return switch (conditionType) {
            case SERVICE_DOWN, SERVICE_DEGRADED, CRITICAL_ANOMALY -> {
                if (rawThreshold == null) {
                    yield 1.0;
                }
                if (rawThreshold < 1.0) {
                    throw new IllegalArgumentException(
                            "Threshold for %s must be at least 1".formatted(conditionType)
                    );
                }
                yield rawThreshold;
            }
            case HIGH_SERVICE_RESPONSE_TIME, HIGH_REQUEST_LATENCY -> {
                if (rawThreshold == null || rawThreshold <= 0.0) {
                    throw new IllegalArgumentException(
                            "Latency threshold for %s must be greater than 0 ms".formatted(conditionType)
                    );
                }
                yield rawThreshold;
            }
            case HIGH_ERROR_RATE -> {
                if (rawThreshold == null || rawThreshold <= 0.0 || rawThreshold > MAX_ERROR_RATE_PERCENT) {
                    throw new IllegalArgumentException(
                            "Error rate threshold must be between 0 (exclusive) and 100 percent"
                    );
                }
                yield rawThreshold;
            }
        };
    }

    private int validateInterval(Integer intervalSeconds) {
        int value = intervalSeconds != null ? intervalSeconds : DEFAULT_INTERVAL_SECONDS;
        if (value < 10 || value > 86_400) {
            throw new IllegalArgumentException("Evaluation interval must be between 10 and 86400 seconds");
        }
        return value;
    }

    private int validateCooldown(Integer cooldownSeconds) {
        int value = cooldownSeconds != null ? cooldownSeconds : DEFAULT_COOLDOWN_SECONDS;
        if (value < 0 || value > 86_400) {
            throw new IllegalArgumentException("Cooldown period must be between 0 and 86400 seconds");
        }
        return value;
    }

    private String normalizeTargetService(String serviceName) {
        if (serviceName == null || serviceName.isBlank()) {
            return null;
        }
        return serviceName.trim();
    }
}
