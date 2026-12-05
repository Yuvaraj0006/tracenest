package com.tracenest.health.dto;

import java.time.Instant;

/**
 * ServiceHealthSummaryResponse – Aggregated health counts across all registered services.
 */
public record ServiceHealthSummaryResponse(
        long totalServices,
        long upCount,
        long downCount,
        long degradedCount,
        long unknownCount,
        Instant evaluatedAt
) {
}
