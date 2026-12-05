package com.tracenest.rca.model;

import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.criticalpath.dto.CriticalPathResponse;

import java.util.*;

/**
 * TraceEvidenceBundle – Collected telemetry evidence assembled across Steps 6–8
 * for root cause scoring and narrative explanation.
 */
public record TraceEvidenceBundle(
        List<String> examinedTraceIds,
        List<TraceAnalysisResponse> traceAnalyses,
        List<CriticalPathResponse> criticalPaths,
        Map<String, CandidateMetrics> candidatesByKey,
        Map<String, Set<String>> serviceDependencies,
        int failedTraceCount,
        List<String> diagnosticWarnings
) {
    public TraceEvidenceBundle {
        examinedTraceIds = examinedTraceIds != null ? Collections.unmodifiableList(examinedTraceIds) : List.of();
        traceAnalyses = traceAnalyses != null ? Collections.unmodifiableList(traceAnalyses) : List.of();
        criticalPaths = criticalPaths != null ? Collections.unmodifiableList(criticalPaths) : List.of();
        candidatesByKey = candidatesByKey != null ? Collections.unmodifiableMap(candidatesByKey) : Map.of();
        serviceDependencies = serviceDependencies != null ? Collections.unmodifiableMap(serviceDependencies) : Map.of();
        diagnosticWarnings = diagnosticWarnings != null ? Collections.unmodifiableList(diagnosticWarnings) : List.of();
    }
}
