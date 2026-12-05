package com.tracenest.criticalpath.dto;

import com.tracenest.criticalpath.model.ExecutionMode;

import java.util.Collections;
import java.util.List;

/**
 * BottleneckAnalysisResponse – Ranked operation and service latency bottlenecks
 * derived from critical path execution and parallelism analysis.
 */
public record BottleneckAnalysisResponse(
        String traceId,
        long totalTraceDurationMs,
        long criticalPathDurationMs,
        BottleneckItem primaryBottleneck,
        List<BottleneckItem> bottleneckOperations,
        List<ServiceBottleneck> serviceBottlenecks,
        List<String> sequentialSpanIds,
        List<ParallelExecutionInfo> parallelSpans,
        long parallelWorkShadowedMs,
        List<String> analysisWarnings
) {
    public BottleneckAnalysisResponse {
        bottleneckOperations = bottleneckOperations != null
                ? Collections.unmodifiableList(bottleneckOperations)
                : Collections.emptyList();
        serviceBottlenecks = serviceBottlenecks != null
                ? Collections.unmodifiableList(serviceBottlenecks)
                : Collections.emptyList();
        sequentialSpanIds = sequentialSpanIds != null
                ? Collections.unmodifiableList(sequentialSpanIds)
                : Collections.emptyList();
        parallelSpans = parallelSpans != null
                ? Collections.unmodifiableList(parallelSpans)
                : Collections.emptyList();
        analysisWarnings = analysisWarnings != null
                ? Collections.unmodifiableList(analysisWarnings)
                : Collections.emptyList();
    }

    /**
     * Ranked operation-level bottleneck on the critical path.
     */
    public record BottleneckItem(
            String spanId,
            String serviceName,
            String operationName,
            long criticalContributionMs,
            long totalSpanDurationMs,
            double latencyContributionPercentage,
            String severity,
            ExecutionMode executionMode
    ) {}

    /**
     * Ranked service-level latency contributor on the critical path.
     */
    public record ServiceBottleneck(
            String serviceName,
            long criticalLatencyMs,
            double latencyContributionPercentage,
            int criticalSpanCount
    ) {}

    /**
     * Metadata describing a span that executed concurrently with sibling spans.
     */
    public record ParallelExecutionInfo(
            String spanId,
            String serviceName,
            String operationName,
            long durationMs,
            boolean onCriticalPath,
            List<String> concurrentWithSpanIds
    ) {
        public ParallelExecutionInfo {
            concurrentWithSpanIds = concurrentWithSpanIds != null
                    ? Collections.unmodifiableList(concurrentWithSpanIds)
                    : Collections.emptyList();
        }
    }
}
