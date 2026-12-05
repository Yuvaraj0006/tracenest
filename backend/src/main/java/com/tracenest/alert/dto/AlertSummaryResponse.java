package com.tracenest.alert.dto;

import java.time.Instant;

/**
 * AlertSummaryResponse – Aggregated alert and notification metrics across PostgreSQL records.
 */
public record AlertSummaryResponse(
        long totalAlerts,
        long activeAlerts,
        long acknowledgedAlerts,
        long resolvedAlerts,
        long criticalActiveAlerts,
        long highActiveAlerts,
        long unreadNotifications,
        long enabledRules,
        Instant evaluatedAt
) {
}
