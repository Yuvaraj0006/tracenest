package com.tracenest.anomaly.dto;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.converter.StringListConverter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * AnomalyResponse – Public API representation of a detected microservice anomaly.
 */
public record AnomalyResponse(
        UUID anomalyId,
        String serviceName,
        String operationName,
        AnomalyType anomalyType,
        AnomalySeverity severity,
        double observedValue,
        double expectedBaseline,
        Double baselineStdDev,
        Double deviationScore,
        String metricUnit,
        Instant detectionTimestamp,
        Instant lastSeenTimestamp,
        int occurrenceCount,
        String explanation,
        List<String> relatedTraceIds
) {
    public static AnomalyResponse fromEntity(AnomalyEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AnomalyResponse(
                entity.getId(),
                entity.getServiceName(),
                entity.getOperationName(),
                entity.getAnomalyType(),
                entity.getSeverity(),
                entity.getObservedValue(),
                entity.getExpectedBaseline(),
                entity.getBaselineStdDev(),
                entity.getDeviationScore(),
                entity.getMetricUnit(),
                entity.getDetectedAt(),
                entity.getLastSeenAt(),
                entity.getOccurrenceCount() != null ? entity.getOccurrenceCount() : 1,
                entity.getExplanation(),
                StringListConverter.immutableSafeCopy(entity.getRelatedTraceIds())
        );
    }
}
