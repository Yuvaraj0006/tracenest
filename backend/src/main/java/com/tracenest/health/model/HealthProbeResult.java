package com.tracenest.health.model;

import java.time.Instant;

/**
 * HealthProbeResult – Immutable outcome of a single health check attempt.
 */
public record HealthProbeResult(
        ServiceHealthStatus status,
        Long responseTimeMs,
        Instant checkedAt,
        String errorMessage,
        Integer httpStatusCode
) {
    /**
     * Backward-compatible constructor for non-HTTP outcomes (timeouts, refused connections, etc.).
     */
    public HealthProbeResult(
            ServiceHealthStatus status,
            Long responseTimeMs,
            Instant checkedAt,
            String errorMessage
    ) {
        this(status, responseTimeMs, checkedAt, errorMessage, null);
    }
}
