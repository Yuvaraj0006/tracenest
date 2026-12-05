package com.tracenest.analysis.dto;

import com.tracenest.entity.TraceEntity;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * ErrorAnalysisResponse – System-wide and per-service error telemetry statistics.
 */
public record ErrorAnalysisResponse(
        long totalTraces,
        long failedTraceCount,
        double traceErrorPercentage,
        long totalSpans,
        long errorSpanCount,
        double spanErrorPercentage,
        List<ServiceErrorSummary> serviceErrors,
        List<FailedTraceSummary> recentFailedTraces,
        List<SpanAnalysisResponse> recentErrorSpans
) {
    public ErrorAnalysisResponse {
        serviceErrors = serviceErrors != null ? Collections.unmodifiableList(serviceErrors) : Collections.emptyList();
        recentFailedTraces = recentFailedTraces != null ? Collections.unmodifiableList(recentFailedTraces) : Collections.emptyList();
        recentErrorSpans = recentErrorSpans != null ? Collections.unmodifiableList(recentErrorSpans) : Collections.emptyList();
    }

    /**
     * Error summary metrics grouped by service name.
     */
    public record ServiceErrorSummary(
            String serviceName,
            long totalRequests,
            long failedRequests,
            double requestErrorPercentage,
            long totalSpans,
            long errorSpans,
            double spanErrorPercentage
    ) {}

    /**
     * Compact summary of a failed HTTP request trace.
     */
    public record FailedTraceSummary(
            String traceId,
            String serviceName,
            String endpoint,
            String httpMethod,
            Integer statusCode,
            long durationMs,
            Instant timestamp
    ) {
        public static FailedTraceSummary fromEntity(TraceEntity entity) {
            if (entity == null) {
                return null;
            }
            return new FailedTraceSummary(
                    entity.getTraceId(),
                    entity.getServiceName(),
                    entity.getEndpoint(),
                    entity.getHttpMethod(),
                    entity.getStatusCode(),
                    entity.getDurationMs() != null ? entity.getDurationMs() : 0L,
                    entity.getTimestamp()
            );
        }
    }
}
