package com.tracenest.anomaly.model;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * DetectedAnomalyCandidate – Ephemeral anomaly finding produced by detectors
 * prior to deduplication and persistence.
 */
public record DetectedAnomalyCandidate(
        String serviceName,
        String operationName,
        AnomalyType anomalyType,
        AnomalySeverity severity,
        double observedValue,
        double expectedBaseline,
        double baselineStdDev,
        double deviationScore,
        String metricUnit,
        Instant eventTimestamp,
        String deduplicationKey,
        String explanation,
        List<String> relatedTraceIds
) {
    public DetectedAnomalyCandidate {
        relatedTraceIds = relatedTraceIds != null
                ? Collections.unmodifiableList(relatedTraceIds)
                : Collections.emptyList();
    }
}
