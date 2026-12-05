package com.tracenest.anomaly.dto;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * DetectionRunResponse – Summary of a single anomaly detection execution cycle.
 */
public record DetectionRunResponse(
        Instant executedAt,
        int tracesEvaluated,
        int spansEvaluated,
        int newAnomaliesCreated,
        int existingAnomaliesUpdated,
        boolean skippedBecauseAlreadyRunning,
        List<AnomalyResponse> alerts
) {
    public DetectionRunResponse {
        alerts = alerts != null ? Collections.unmodifiableList(alerts) : Collections.emptyList();
    }
}
