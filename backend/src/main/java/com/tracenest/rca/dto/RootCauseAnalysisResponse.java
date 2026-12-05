package com.tracenest.rca.dto;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.entity.IncidentEntity;
import com.tracenest.entity.converter.StringListConverter;
import com.tracenest.rca.model.IncidentStatus;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * RootCauseAnalysisResponse – Evidence-based Root Cause Analysis (RCA) result and
 * grouped incident summary returned by TraceNest RCA endpoints.
 */
public record RootCauseAnalysisResponse(
        UUID incidentId,
        IncidentStatus status,
        boolean conclusive,
        List<UUID> relatedAnomalyIds,
        List<String> affectedServices,
        String suspectedRootCause,
        String affectedOperation,
        AnomalySeverity severity,
        double confidenceScore,
        String confidenceLevel,
        String problemSummary,
        String rootCauseRationale,
        List<String> examinedTraceIds,
        List<String> evidence,
        List<String> contributingFactors,
        List<String> recommendedInvestigation,
        Instant analysisTimestamp
) {
    public RootCauseAnalysisResponse {
        relatedAnomalyIds = relatedAnomalyIds != null ? Collections.unmodifiableList(relatedAnomalyIds) : List.of();
        affectedServices = affectedServices != null ? Collections.unmodifiableList(affectedServices) : List.of();
        examinedTraceIds = examinedTraceIds != null ? Collections.unmodifiableList(examinedTraceIds) : List.of();
        evidence = evidence != null ? Collections.unmodifiableList(evidence) : List.of();
        contributingFactors = contributingFactors != null ? Collections.unmodifiableList(contributingFactors) : List.of();
        recommendedInvestigation = recommendedInvestigation != null ? Collections.unmodifiableList(recommendedInvestigation) : List.of();
    }

    public static RootCauseAnalysisResponse fromEntity(IncidentEntity entity) {
        if (entity == null) {
            return null;
        }
        List<UUID> anomalyIds = entity.getRelatedAnomalyIds() != null
                ? entity.getRelatedAnomalyIds().stream()
                        .map(UUID::fromString)
                        .toList()
                : List.of();

        double score = entity.getConfidenceScore() != null ? entity.getConfidenceScore() : 0.0;
        boolean isConclusive = Boolean.TRUE.equals(entity.getConclusive());

        return new RootCauseAnalysisResponse(
                entity.getId(),
                entity.getStatus(),
                isConclusive,
                anomalyIds,
                StringListConverter.immutableSafeCopy(entity.getAffectedServices()),
                entity.getSuspectedRootCause(),
                entity.getAffectedOperation(),
                entity.getSeverity(),
                score,
                classifyConfidenceLevel(score, isConclusive),
                entity.getProblemSummary(),
                entity.getRootCauseRationale(),
                StringListConverter.immutableSafeCopy(entity.getExaminedTraceIds()),
                StringListConverter.immutableSafeCopy(entity.getEvidence()),
                StringListConverter.immutableSafeCopy(entity.getContributingFactors()),
                StringListConverter.immutableSafeCopy(entity.getRecommendedInvestigation()),
                entity.getAnalysisTimestamp()
        );
    }

    public static String classifyConfidenceLevel(double confidenceScore, boolean conclusive) {
        if (!conclusive || confidenceScore < 0.35) {
            return "INCONCLUSIVE";
        }
        if (confidenceScore >= 0.75) {
            return "HIGH";
        }
        if (confidenceScore >= 0.50) {
            return "MODERATE";
        }
        return "LOW";
    }
}
