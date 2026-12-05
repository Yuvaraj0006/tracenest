package com.tracenest.entity;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * AlertRuleEntity – Persistent configuration for an automated TraceNest alert rule.
 */
@Entity
@Table(
        name = "alert_rules",
        indexes = {
                @Index(name = "idx_alert_rules_name", columnList = "rule_name", unique = true),
                @Index(name = "idx_alert_rules_enabled", columnList = "enabled"),
                @Index(name = "idx_alert_rules_condition", columnList = "condition_type")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class AlertRuleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank(message = "Rule name must not be blank")
    @Size(max = 120, message = "Rule name must not exceed 120 characters")
    @Column(name = "rule_name", nullable = false, unique = true, length = 120)
    private String ruleName;

    @Size(max = 500, message = "Description must not exceed 500 characters")
    @Column(name = "description", length = 500)
    private String description;

    @NotNull(message = "Condition type is required")
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_type", nullable = false, length = 40)
    private AlertConditionType conditionType;

    /** Optional target service filter; null or blank evaluates all monitored services. */
    @Size(max = 100, message = "Target service name must not exceed 100 characters")
    @Column(name = "target_service_name", length = 100)
    private String targetServiceName;

    @NotNull(message = "Threshold value is required")
    @Column(name = "threshold_value", nullable = false)
    private Double thresholdValue;

    @NotNull(message = "Evaluation interval is required")
    @Builder.Default
    @Column(name = "evaluation_interval_seconds", nullable = false)
    private Integer evaluationIntervalSeconds = 60;

    @NotNull(message = "Cooldown period is required")
    @Builder.Default
    @Column(name = "cooldown_seconds", nullable = false)
    private Integer cooldownSeconds = 300;

    @NotNull(message = "Severity is required")
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AlertSeverity severity;

    @Builder.Default
    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "last_evaluated_at")
    private Instant lastEvaluatedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (evaluationIntervalSeconds == null) {
            evaluationIntervalSeconds = 60;
        }
        if (cooldownSeconds == null) {
            cooldownSeconds = 300;
        }
    }
}
