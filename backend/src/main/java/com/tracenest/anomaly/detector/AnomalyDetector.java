package com.tracenest.anomaly.detector;

import com.tracenest.anomaly.model.DetectedAnomalyCandidate;

import java.util.List;

/**
 * AnomalyDetector – Contract implemented by each specialized anomaly detection strategy.
 */
public interface AnomalyDetector {

    /**
     * Evaluate the current telemetry context and return any detected anomaly candidates.
     */
    List<DetectedAnomalyCandidate> detect(AnomalyDetectionContext context);
}
