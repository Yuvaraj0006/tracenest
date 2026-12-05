package com.tracenest.tracing.model;

import java.time.Instant;

/**
 * Optional server-side filtering criteria for trace queries (`GET /api/v1/traces`).
 */
public record TraceFilterCriteria(
        String service,
        String traceId,
        String status,
        String environment,
        Instant from,
        Instant to,
        String query
) {
    public static TraceFilterCriteria empty() {
        return new TraceFilterCriteria(null, null, null, null, null, null, null);
    }

    public boolean isEmpty() {
        return isBlank(service)
                && isBlank(traceId)
                && isBlank(status)
                && isBlank(environment)
                && from == null
                && to == null
                && isBlank(query);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
