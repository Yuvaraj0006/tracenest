package com.tracenest.alert.scheduler;

import com.tracenest.alert.dto.AlertEvaluationResultResponse;
import com.tracenest.alert.model.AlertingProperties;
import com.tracenest.alert.service.AlertEvaluationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * AlertEvaluationScheduler – Periodically runs automated rule evaluations against
 * real TraceNest monitoring telemetry with overlap protection and exception isolation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertEvaluationScheduler {

    private final AlertEvaluationService alertEvaluationService;
    private final AlertingProperties properties;

    @Scheduled(
            fixedDelayString = "${tracenest.alerting.scheduler.fixed-delay-ms:15000}",
            initialDelayString = "${tracenest.alerting.scheduler.initial-delay-ms:12000}"
    )
    public void evaluateDueAlertRules() {
        if (!properties.getScheduler().isEnabled()) {
            return;
        }

        try {
            AlertEvaluationResultResponse result = alertEvaluationService.evaluateRules(false);
            if (!result.skippedBecauseAlreadyRunning() && result.rulesEvaluated() > 0) {
                log.debug("Scheduled alert evaluation processed {} rule(s): created={}, resolved={}",
                        result.rulesEvaluated(), result.alertsCreated(), result.alertsResolved());
            }
        } catch (Exception ex) {
            log.error("Scheduled alert evaluation cycle failed safely: {}", ex.getMessage());
        }
    }
}
