package com.tracenest.tracing.model;

import com.tracenest.entity.TraceEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * TraceSummaryResponse – Summarized trace information for listing and search results.
 */
public record TraceSummaryResponse(
        UUID id,
        String traceId,
        String serviceName,
        String endpoint,
        String httpMethod,
        Integer statusCode,
        Long durationMs,
        Instant timestamp,
        int spanCount,
        String environment,
        boolean demo
) {
    /**
     * Backward-compatible 9-argument constructor preserving existing callers.
     */
    public TraceSummaryResponse(
            UUID id,
            String traceId,
            String serviceName,
            String endpoint,
            String httpMethod,
            Integer statusCode,
            Long durationMs,
            Instant timestamp,
            int spanCount
    ) {
        this(id, traceId, serviceName, endpoint, httpMethod, statusCode, durationMs, timestamp, spanCount, null, false);
    }

    public static TraceSummaryResponse fromEntity(TraceEntity entity) {
        if (entity == null) {
            return null;
        }
        int spans = entity.getSpans() != null ? entity.getSpans().size() : 0;
        return new TraceSummaryResponse(
                entity.getId(),
                entity.getTraceId(),
                entity.getServiceName(),
                entity.getEndpoint(),
                entity.getHttpMethod(),
                entity.getStatusCode(),
                entity.getDurationMs(),
                entity.getTimestamp(),
                spans,
                entity.getEnvironment(),
                entity.isDemo()
        );
    }
}
