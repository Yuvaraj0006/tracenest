package com.tracenest.entity;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.entity.converter.StringListConverter;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * AnomalyEntity – Persistent record representing an operational anomaly detected
 * from historical and real-time distributed telemetry.
 */
@Entity
@Table(
        name = "anomalies",
        indexes = {
                @Index(name = "idx_anomalies_dedup_key", columnList = "deduplication_key", unique = true),
                @Index(name = "idx_anomalies_service_name", columnList = "service_name"),
                @Index(name = "idx_anomalies_type", columnList = "anomaly_type"),
                @Index(name = "idx_anomalies_severity", columnList = "severity"),
                @Index(name = "idx_anomalies_detected_at", columnList = "detected_at"),
                @Index(name = "idx_anomalies_incident_id", columnList = "incident_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class AnomalyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank(message = "Service name must not be blank")
    @Size(max = 100)
    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @Size(max = 255)
    @Column(name = "operation_name", length = 255)
    private String operationName;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "anomaly_type", nullable = false, length = 40)
    private AnomalyType anomalyType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AnomalySeverity severity;

    @NotNull
    @Column(name = "observed_value", nullable = false)
    private Double observedValue;

    @NotNull
    @Column(name = "expected_baseline", nullable = false)
    private Double expectedBaseline;

    @Column(name = "baseline_std_dev")
    private Double baselineStdDev;

    @Column(name = "deviation_score")
    private Double deviationScore;

    @NotBlank
    @Size(max = 20)
    @Column(name = "metric_unit", nullable = false, length = 20)
    private String metricUnit;

    @NotNull
    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @NotNull
    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @NotNull
    @Builder.Default
    @Column(name = "occurrence_count", nullable = false)
    private Integer occurrenceCount = 1;

    @NotBlank
    @Size(max = 255)
    @Column(name = "deduplication_key", nullable = false, unique = true, length = 255)
    private String deduplicationKey;

    @NotBlank
    @Size(max = 1000)
    @Column(name = "explanation", nullable = false, length = 1000)
    private String explanation;

    @Convert(converter = StringListConverter.class)
    @Builder.Default
    @Column(name = "related_trace_ids", length = 2000)
    private List<String> relatedTraceIds = new ArrayList<>();

    @Column(name = "incident_id")
    private UUID incidentId;
}
