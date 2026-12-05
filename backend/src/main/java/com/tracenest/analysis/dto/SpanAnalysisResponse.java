package com.tracenest.analysis.dto;

import com.tracenest.entity.SpanEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * SpanAnalysisResponse – Analyzed span metrics including duration, contribution percentage,
 * error indicator, and hierarchy orphan flag.
 */
public record SpanAnalysisResponse(
        UUID id,
        String spanId,
        String parentSpanId,
        String traceId,
        String serviceName,
        String operationName,
        Instant startTime,
        Instant endTime,
        long durationMs,
        String status,
        boolean error,
        double percentageOfTraceDuration,
        boolean orphan
) {
    /**
     * Create a SpanAnalysisResponse from a SpanEntity without trace-level context
     * (used for paginated slow-span and error-span queries).
     */
    public static SpanAnalysisResponse fromEntity(SpanEntity entity, boolean isError) {
        return fromEntity(entity, isError, 0.0, false);
    }

    /**
     * Create a SpanAnalysisResponse enriched with trace contribution percentage and orphan state.
     */
    public static SpanAnalysisResponse fromEntity(
            SpanEntity entity,
            boolean isError,
            double percentageOfTraceDuration,
            boolean orphan
    ) {
        if (entity == null) {
            return null;
        }
        String resolvedStatus = entity.getStatus() != null && !entity.getStatus().isBlank()
                ? entity.getStatus()
                : (isError ? "ERROR" : "OK");
        long duration = entity.getDurationMs() != null ? entity.getDurationMs() : 0L;

        return new SpanAnalysisResponse(
                entity.getId(),
                entity.getSpanId(),
                entity.getParentSpanId(),
                entity.getTraceId(),
                entity.getServiceName(),
                entity.getOperationName(),
                entity.getStartTime(),
                entity.getEndTime(),
                duration,
                resolvedStatus,
                isError,
                percentageOfTraceDuration,
                orphan
        );
    }
}
