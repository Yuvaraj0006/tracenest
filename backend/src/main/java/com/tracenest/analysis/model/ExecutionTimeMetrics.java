package com.tracenest.analysis.model;

import com.tracenest.entity.SpanEntity;

import java.util.Collections;
import java.util.Map;

/**
 * ExecutionTimeMetrics – Computed timing analysis across a trace and its spans.
 */
public record ExecutionTimeMetrics(
        long totalTraceDurationMs,
        double averageSpanDurationMs,
        long minSpanDurationMs,
        long maxSpanDurationMs,
        SpanEntity slowestSpan,
        String slowestService,
        Map<String, Long> serviceExecutionTimeMs,
        Map<String, Double> spanPercentageBySpanId
) {
    public ExecutionTimeMetrics {
        serviceExecutionTimeMs = serviceExecutionTimeMs != null
                ? Collections.unmodifiableMap(serviceExecutionTimeMs)
                : Collections.emptyMap();
        spanPercentageBySpanId = spanPercentageBySpanId != null
                ? Collections.unmodifiableMap(spanPercentageBySpanId)
                : Collections.emptyMap();
    }
}
