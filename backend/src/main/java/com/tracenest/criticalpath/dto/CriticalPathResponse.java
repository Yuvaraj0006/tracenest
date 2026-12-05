package com.tracenest.criticalpath.dto;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * CriticalPathResponse – Detailed critical execution path and latency attribution report.
 */
public record CriticalPathResponse(
        String traceId,
        long totalTraceDurationMs,
        long criticalPathDurationMs,
        List<CriticalSpanDto> criticalPathSpans,
        String slowestService,
        String slowestOperation,
        long bottleneckDurationMs,
        double latencyContributionPercentage,
        List<String> analysisWarnings,
        List<String> sequentialSpanIds,
        List<String> parallelSpanIds,
        Map<String, Long> serviceLatencyContributionsMs
) {
    public CriticalPathResponse {
        criticalPathSpans = criticalPathSpans != null
                ? Collections.unmodifiableList(criticalPathSpans)
                : Collections.emptyList();
        analysisWarnings = analysisWarnings != null
                ? Collections.unmodifiableList(analysisWarnings)
                : Collections.emptyList();
        sequentialSpanIds = sequentialSpanIds != null
                ? Collections.unmodifiableList(sequentialSpanIds)
                : Collections.emptyList();
        parallelSpanIds = parallelSpanIds != null
                ? Collections.unmodifiableList(parallelSpanIds)
                : Collections.emptyList();
        serviceLatencyContributionsMs = serviceLatencyContributionsMs != null
                ? Collections.unmodifiableMap(serviceLatencyContributionsMs)
                : Collections.emptyMap();
    }
}
