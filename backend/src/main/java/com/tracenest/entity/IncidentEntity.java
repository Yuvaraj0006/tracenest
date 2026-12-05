package com.tracenest.entity;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.entity.converter.JsonStringListConverter;
import com.tracenest.entity.converter.StringListConverter;
import com.tracenest.rca.model.IncidentStatus;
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
 * IncidentEntity – Groups correlated anomalies into a single deduplicated incident
 * and persists the evidence-based Root Cause Analysis (RCA) findings.
 */
@Entity
@Table(
        name = "incidents",
        indexes = {
                @Index(name = "idx_incidents_key", columnList = "incident_key", unique = true),
                @Index(name = "idx_incidents_primary_anomaly", columnList = "primary_anomaly_id"),
                @Index(name = "idx_incidents_status", columnList = "status"),
                @Index(name = "idx_incidents_severity", columnList = "severity"),
                @Index(name = "idx_incidents_analysis_ts", columnList = "analysis_timestamp")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class IncidentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank
    @Size(max = 255)
    @Column(name = "incident_key", nullable = false, unique = true, length = 255)
    private String incidentKey;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private IncidentStatus status;

    @NotNull
    @Column(name = "primary_anomaly_id", nullable = false)
    private UUID primaryAnomalyId;

    @Convert(converter = StringListConverter.class)
    @Builder.Default
    @Column(name = "related_anomaly_ids", length = 2000)
    private List<String> relatedAnomalyIds = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    @Builder.Default
    @Column(name = "affected_services", length = 1500)
    private List<String> affectedServices = new ArrayList<>();

    @NotBlank
    @Size(max = 500)
    @Column(name = "suspected_root_cause", nullable = false, length = 500)
    private String suspectedRootCause;

    @Size(max = 255)
    @Column(name = "affected_operation", length = 255)
    private String affectedOperation;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AnomalySeverity severity;

    @NotNull
    @Column(name = "confidence_score", nullable = false)
    private Double confidenceScore;

    @NotNull
    @Column(name = "conclusive", nullable = false)
    private Boolean conclusive;

    @Convert(converter = JsonStringListConverter.class)
    @Builder.Default
    @Column(name = "evidence", length = 4000)
    private List<String> evidence = new ArrayList<>();

    @Convert(converter = JsonStringListConverter.class)
    @Builder.Default
    @Column(name = "contributing_factors", length = 4000)
    private List<String> contributingFactors = new ArrayList<>();

    @Convert(converter = JsonStringListConverter.class)
    @Builder.Default
    @Column(name = "recommended_investigation", length = 4000)
    private List<String> recommendedInvestigation = new ArrayList<>();

    @Convert(converter = StringListConverter.class)
    @Builder.Default
    @Column(name = "examined_trace_ids", length = 2000)
    private List<String> examinedTraceIds = new ArrayList<>();

    @NotBlank
    @Size(max = 1000)
    @Column(name = "problem_summary", nullable = false, length = 1000)
    private String problemSummary;

    @NotBlank
    @Size(max = 1500)
    @Column(name = "root_cause_rationale", nullable = false, length = 1500)
    private String rootCauseRationale;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @NotNull
    @Column(name = "analysis_timestamp", nullable = false)
    private Instant analysisTimestamp;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (analysisTimestamp == null) {
            analysisTimestamp = now;
        }
    }
}
