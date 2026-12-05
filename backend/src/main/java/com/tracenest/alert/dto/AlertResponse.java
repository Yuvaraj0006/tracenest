package com.tracenest.alert.dto;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * AlertResponse – API representation of a triggered or historical alert.
 */
public record AlertResponse(
        UUID id,
        UUID ruleId,
        String ruleName,
        AlertConditionType conditionType,
        String serviceName,
        String title,
        String message,
        AlertSeverity severity,
        AlertStatus status,
        Double observedValue,
        Double thresholdValue,
        String metricUnit,
        UUID relatedAnomalyId,
        Integer occurrenceCount,
        Instant createdAt,
        Instant updatedAt,
        Instant lastTriggeredAt,
        Instant acknowledgedAt,
        String acknowledgedBy,
        Instant resolvedAt,
        String resolutionNote,
        boolean demo
) {
    /**
     * Backward-compatible constructor omitting demo flag.
     */
    public AlertResponse(
            UUID id,
            UUID ruleId,
            String ruleName,
            AlertConditionType conditionType,
            String serviceName,
            String title,
            String message,
            AlertSeverity severity,
            AlertStatus status,
            Double observedValue,
            Double thresholdValue,
            String metricUnit,
            UUID relatedAnomalyId,
            Integer occurrenceCount,
            Instant createdAt,
            Instant updatedAt,
            Instant lastTriggeredAt,
            Instant acknowledgedAt,
            String acknowledgedBy,
            Instant resolvedAt,
            String resolutionNote
    ) {
        this(
                id,
                ruleId,
                ruleName,
                conditionType,
                serviceName,
                title,
                message,
                severity,
                status,
                observedValue,
                thresholdValue,
                metricUnit,
                relatedAnomalyId,
                occurrenceCount,
                createdAt,
                updatedAt,
                lastTriggeredAt,
                acknowledgedAt,
                acknowledgedBy,
                resolvedAt,
                resolutionNote,
                false
        );
    }

    public static AlertResponse fromEntity(AlertEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AlertResponse(
                entity.getId(),
                entity.getRuleId(),
                entity.getRuleName(),
                entity.getConditionType(),
                entity.getServiceName(),
                entity.getTitle(),
                entity.getMessage(),
                entity.getSeverity(),
                entity.getStatus(),
                entity.getObservedValue(),
                entity.getThresholdValue(),
                entity.getMetricUnit(),
                entity.getRelatedAnomalyId(),
                entity.getOccurrenceCount(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getLastTriggeredAt(),
                entity.getAcknowledgedAt(),
                entity.getAcknowledgedBy(),
                entity.getResolvedAt(),
                entity.getResolutionNote(),
                entity.isDemo()
        );
    }
}
