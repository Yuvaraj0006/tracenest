package com.tracenest.alert.dto;

import java.time.Instant;

/**
 * AlertEvaluationResultResponse – Summary returned by scheduled or manual rule evaluations.
 */
public record AlertEvaluationResultResponse(
        int rulesEvaluated,
        int alertsCreated,
        int alertsUpdated,
        int alertsResolved,
        int notificationsCreated,
        boolean skippedBecauseAlreadyRunning,
        Instant evaluatedAt
) {
}
