package com.tracenest.analysis.dto;

import com.tracenest.analysis.model.SpanHierarchyNode;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * TraceAnalysisResponse – Comprehensive execution time, error, and parent-child
 * hierarchy analysis for a distributed trace.
 */
public record TraceAnalysisResponse(
        String traceId,
        String serviceName,
        String endpoint,
        String httpMethod,
        Integer statusCode,
        boolean failedRequest,
        Instant timestamp,
        long totalDurationMs,
        int spanCount,
        double averageSpanDurationMs,
        long minSpanDurationMs,
        long maxSpanDurationMs,
        SpanAnalysisResponse slowestSpan,
        String slowestService,
        Map<String, Long> serviceExecutionTimeMs,
        long errorSpanCount,
        double errorPercentage,
        Map<String, Long> errorsByService,
        boolean traceComplete,
        int maxDepth,
        List<String> missingParentSpanIds,
        List<String> orphanedSpanIds,
        List<String> relationshipIssues,
        List<SpanAnalysisResponse> spans,
        List<SpanHierarchyNode> spanHierarchy
) {
    public TraceAnalysisResponse {
        serviceExecutionTimeMs = serviceExecutionTimeMs != null
                ? Collections.unmodifiableMap(serviceExecutionTimeMs)
                : Collections.emptyMap();
        errorsByService = errorsByService != null
                ? Collections.unmodifiableMap(errorsByService)
                : Collections.emptyMap();
        missingParentSpanIds = missingParentSpanIds != null
                ? Collections.unmodifiableList(missingParentSpanIds)
                : Collections.emptyList();
        orphanedSpanIds = orphanedSpanIds != null
                ? Collections.unmodifiableList(orphanedSpanIds)
                : Collections.emptyList();
        relationshipIssues = relationshipIssues != null
                ? Collections.unmodifiableList(relationshipIssues)
                : Collections.emptyList();
        spans = spans != null
                ? Collections.unmodifiableList(spans)
                : Collections.emptyList();
        spanHierarchy = spanHierarchy != null
                ? Collections.unmodifiableList(spanHierarchy)
                : Collections.emptyList();
    }
}
