package com.tracenest.alert.dto;

import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.NotificationEventType;
import com.tracenest.entity.NotificationEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * NotificationResponse – API representation of an in-app operational notification.
 */
public record NotificationResponse(
        UUID id,
        UUID alertId,
        String serviceName,
        String title,
        String message,
        AlertSeverity severity,
        NotificationEventType eventType,
        String channel,
        String webhookDeliveryStatus,
        boolean read,
        Instant createdAt,
        Instant readAt
) {
    public static NotificationResponse fromEntity(NotificationEntity entity) {
        if (entity == null) {
            return null;
        }
        return new NotificationResponse(
                entity.getId(),
                entity.getAlertId(),
                entity.getServiceName(),
                entity.getTitle(),
                entity.getMessage(),
                entity.getSeverity(),
                entity.getEventType(),
                entity.getChannel(),
                entity.getWebhookDeliveryStatus(),
                entity.isRead(),
                entity.getCreatedAt(),
                entity.getReadAt()
        );
    }
}
