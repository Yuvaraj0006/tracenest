package com.tracenest.anomaly.scheduler;

import com.tracenest.anomaly.dto.DetectionRunResponse;
import com.tracenest.anomaly.model.AnomalyDetectionProperties;
import com.tracenest.anomaly.service.AnomalyDetectionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * AnomalyDetectionScheduler – Periodically triggers incremental anomaly detection
 * with fixed-delay scheduling, overlap protection, and exception isolation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnomalyDetectionScheduler {

    private final AnomalyDetectionService detectionService;
    private final AnomalyDetectionProperties properties;

    /**
     * Periodically evaluates newly ingested trace telemetry without overlapping runs
     * and isolates failures so background analysis never interrupts the main application.
     */
    @Scheduled(
            fixedDelayString = "${tracenest.anomaly.scheduler.fixed-delay-ms:60000}",
            initialDelayString = "${tracenest.anomaly.scheduler.initial-delay-ms:15000}"
    )
    public void runPeriodicDetection() {
        if (!properties.getScheduler().isEnabled()) {
            return;
        }

        try {
            // Skip unnecessary cycles when no new data arrived within the current evaluation interval
            Instant lastProcessed = detectionService.getLastProcessedAt();
            boolean evalWindowElapsed = lastProcessed == null
                    || Duration.between(lastProcessed, Instant.now()).toMinutes() >= Math.max(
                            1, properties.getBaseline().getEvaluationWindowMinutes()
                    );

            if (!evalWindowElapsed && !detectionService.hasNewTelemetrySinceLastRun()) {
                log.debug("Skipping scheduled anomaly detection: no new telemetry since {}", lastProcessed);
                return;
            }

            DetectionRunResponse result = detectionService.runDetection();
            if (!result.skippedBecauseAlreadyRunning() && (result.newAnomaliesCreated() > 0 || result.existingAnomaliesUpdated() > 0)) {
                log.info(
                        "Scheduled anomaly detection completed: traces={}, spans={}, created={}, updated={}",
                        result.tracesEvaluated(), result.spansEvaluated(),
                        result.newAnomaliesCreated(), result.existingAnomaliesUpdated()
                );
            }
        } catch (Exception ex) {
            log.error("Scheduled anomaly detection cycle failed safely: {}", ex.getMessage(), ex);
        }
    }
}
