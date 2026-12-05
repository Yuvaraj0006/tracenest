package com.tracenest.criticalpath.model;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * CriticalPathResult – Complete output of the critical path graph algorithm.
 */
public record CriticalPathResult(
        long totalTraceDurationMs,
        long criticalPathDurationMs,
        List<CriticalSpanContribution> criticalSpans,
        List<String> sequentialSpanIds,
        List<String> parallelSpanIds,
        long parallelWorkShadowedMs,
        Map<String, Long> serviceLatencyContributionsMs,
        String slowestService,
        CriticalSpanContribution primaryBottleneck,
        List<String> algorithmWarnings
) {
    public CriticalPathResult {
        criticalSpans = criticalSpans != null ? Collections.unmodifiableList(criticalSpans) : Collections.emptyList();
        sequentialSpanIds = sequentialSpanIds != null ? Collections.unmodifiableList(sequentialSpanIds) : Collections.emptyList();
        parallelSpanIds = parallelSpanIds != null ? Collections.unmodifiableList(parallelSpanIds) : Collections.emptyList();
        serviceLatencyContributionsMs = serviceLatencyContributionsMs != null
                ? Collections.unmodifiableMap(serviceLatencyContributionsMs)
                : Collections.emptyMap();
        algorithmWarnings = algorithmWarnings != null ? Collections.unmodifiableList(algorithmWarnings) : Collections.emptyList();
    }
}
