package com.tracenest.anomaly.dto;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;

/**
 * AnomalySummaryResponse – Aggregated anomaly counts broken down by severity,
 * anomaly type, and service.
 */
public record AnomalySummaryResponse(
        long totalAnomalies,
        Map<AnomalySeverity, Long> countsBySeverity,
        Map<AnomalyType, Long> countsByType,
        Map<String, Long> countsByService,
        Instant latestDetectedAt
) {
    public AnomalySummaryResponse {
        countsBySeverity = countsBySeverity != null ? Collections.unmodifiableMap(countsBySeverity) : Collections.emptyMap();
        countsByType = countsByType != null ? Collections.unmodifiableMap(countsByType) : Collections.emptyMap();
        countsByService = countsByService != null ? Collections.unmodifiableMap(countsByService) : Collections.emptyMap();
    }
}
