package com.tracenest.alert.dto;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.entity.AlertRuleEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * AlertRuleResponse – API representation of a configured alert rule.
 */
public record AlertRuleResponse(
        UUID id,
        String ruleName,
        String description,
        AlertConditionType conditionType,
        String targetServiceName,
        Double thresholdValue,
        Integer evaluationIntervalSeconds,
        Integer cooldownSeconds,
        AlertSeverity severity,
        boolean enabled,
        Instant lastEvaluatedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static AlertRuleResponse fromEntity(AlertRuleEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AlertRuleResponse(
                entity.getId(),
                entity.getRuleName(),
                entity.getDescription(),
                entity.getConditionType(),
                entity.getTargetServiceName(),
                entity.getThresholdValue(),
                entity.getEvaluationIntervalSeconds(),
                entity.getCooldownSeconds(),
                entity.getSeverity(),
                entity.isEnabled(),
                entity.getLastEvaluatedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
