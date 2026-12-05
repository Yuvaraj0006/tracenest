package com.tracenest.entity;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * AlertEntity – Persistent lifecycle record for an operational alert triggered
 * by an {@link AlertRuleEntity} against real telemetry data.
 */
@Entity
@Table(
        name = "alerts",
        indexes = {
                @Index(name = "idx_alerts_status", columnList = "status"),
                @Index(name = "idx_alerts_severity", columnList = "severity"),
                @Index(name = "idx_alerts_service", columnList = "service_name"),
                @Index(name = "idx_alerts_dedup", columnList = "deduplication_key, status"),
                @Index(name = "idx_alerts_created_at", columnList = "created_at")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class AlertEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "rule_id")
    private UUID ruleId;

    @NotBlank
    @Size(max = 120)
    @Column(name = "rule_name", nullable = false, length = 120)
    private String ruleName;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false, length = 40)
    private AlertConditionType conditionType;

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
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AlertStatus status = AlertStatus.ACTIVE;

    @NotBlank
    @Size(max = 255)
    @Column(name = "deduplication_key", nullable = false, length = 255)
    private String deduplicationKey;

    @Column(name = "observed_value")
    private Double observedValue;

    @Column(name = "threshold_value")
    private Double thresholdValue;

    @Size(max = 30)
    @Column(name = "metric_unit", length = 30)
    private String metricUnit;

    @Column(name = "related_anomaly_id")
    private UUID relatedAnomalyId;

    @Builder.Default
    @Column(name = "occurrence_count", nullable = false)
    private Integer occurrenceCount = 1;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @NotNull
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @NotNull
    @Column(name = "last_triggered_at", nullable = false)
    private Instant lastTriggeredAt;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Size(max = 100)
    @Column(name = "acknowledged_by", length = 100)
    private String acknowledgedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Size(max = 500)
    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;

    @Builder.Default
    @Column(name = "is_demo", nullable = false)
    private boolean demo = false;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (lastTriggeredAt == null) {
            lastTriggeredAt = now;
        }
        if (status == null) {
            status = AlertStatus.ACTIVE;
        }
        if (occurrenceCount == null) {
            occurrenceCount = 1;
        }
    }
}
