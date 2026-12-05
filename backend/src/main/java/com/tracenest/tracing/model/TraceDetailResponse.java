package com.tracenest.tracing.model;

import com.tracenest.entity.TraceEntity;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * TraceDetailResponse – Comprehensive view of a trace including all child spans.
 */
public record TraceDetailResponse(
        UUID id,
        String traceId,
        String serviceName,
        String endpoint,
        String httpMethod,
        Integer statusCode,
        Long durationMs,
        Instant timestamp,
        String environment,
        boolean demo,
        List<SpanResponse> spans
) {
    /**
     * Backward-compatible constructor preserving existing 9-argument callers.
     */
    public TraceDetailResponse(
            UUID id,
            String traceId,
            String serviceName,
            String endpoint,
            String httpMethod,
            Integer statusCode,
            Long durationMs,
            Instant timestamp,
            List<SpanResponse> spans
    ) {
        this(id, traceId, serviceName, endpoint, httpMethod, statusCode, durationMs, timestamp, null, false, spans);
    }

    public static TraceDetailResponse of(TraceEntity entity, List<SpanResponse> spans) {
        if (entity == null) {
            return null;
        }
        return new TraceDetailResponse(
                entity.getId(),
                entity.getTraceId(),
                entity.getServiceName(),
                entity.getEndpoint(),
                entity.getHttpMethod(),
                entity.getStatusCode(),
                entity.getDurationMs(),
                entity.getTimestamp(),
                entity.getEnvironment(),
                entity.isDemo(),
                spans != null ? spans : Collections.emptyList()
        );
    }
}
