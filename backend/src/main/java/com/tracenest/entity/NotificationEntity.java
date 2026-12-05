package com.tracenest.entity;

import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.NotificationEventType;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * NotificationEntity – Persistent in-app notification created when alerts trigger or resolve.
 */
@Entity
@Table(
        name = "notifications",
        indexes = {
                @Index(name = "idx_notifications_alert_id", columnList = "alert_id"),
                @Index(name = "idx_notifications_is_read", columnList = "is_read"),
                @Index(name = "idx_notifications_created_at", columnList = "created_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotNull
    @Column(name = "alert_id", nullable = false)
    private UUID alertId;

    @NotBlank
    @Size(max = 100)
    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @NotBlank
    @Size(max = 200)
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @NotBlank
    @Size(max = 1000)
    @Column(name = "message", nullable = false, length = 1000)
    private String message;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AlertSeverity severity;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 30)
    private NotificationEventType eventType;

    @NotBlank
    @Builder.Default
    @Size(max = 30)
    @Column(name = "channel", nullable = false, length = 30)
    private String channel = "IN_APP";

    @Size(max = 30)
    @Column(name = "webhook_delivery_status", length = 30)
    private String webhookDeliveryStatus;

    @Builder.Default
    @Column(name = "is_read", nullable = false)
    private boolean isRead = false;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "read_at")
    private Instant readAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (channel == null || channel.isBlank()) {
            channel = "IN_APP";
        }
    }
}
