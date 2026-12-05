package com.tracenest.rca.model;

import lombok.Getter;

import java.util.*;

/**
 * CandidateMetrics – Accumulates cross-trace, critical-path, error, and anomaly
 * evidence for a single (serviceName, operationName) candidate.
 */
@Getter
public class CandidateMetrics {

    private final String serviceName;
    private final String operationName;

    private final List<Double> criticalPathPercentages = new ArrayList<>();
    private final List<Long> criticalContributionsMs = new ArrayList<>();
    private final Set<String> traceIds = new LinkedHashSet<>();
    private final Set<String> bottleneckOrErrorTraceIds = new LinkedHashSet<>();
    private final Set<String> correlatedAnomalyTypes = new LinkedHashSet<>();
    private final Set<String> failingDependencies = new LinkedHashSet<>();

    private int totalSpanObservations;
    private int errorSpanCount;
    private int leafErrorSpanCount;
    private int propagatedErrorSpanCount;
    private double maxAnomalyZScore;
    private double maxObservedDurationMs;
    private double expectedBaselineMs;

    public CandidateMetrics(String serviceName, String operationName) {
        this.serviceName = serviceName;
        this.operationName = operationName;
    }

    public void recordSpanObservation(
            String traceId,
            long durationMs,
            boolean isError,
            boolean hasFailingChild,
            String failingChildDesc
    ) {
        totalSpanObservations++;
        if (traceId != null) {
            traceIds.add(traceId);
        }
        maxObservedDurationMs = Math.max(maxObservedDurationMs, durationMs);
        if (isError) {
            errorSpanCount++;
            if (traceId != null) {
                bottleneckOrErrorTraceIds.add(traceId);
            }
            if (hasFailingChild) {
                propagatedErrorSpanCount++;
                if (failingChildDesc != null) {
                    failingDependencies.add(failingChildDesc);
                }
            } else {
                leafErrorSpanCount++;
            }
        }
    }

    public void recordCriticalPathContribution(String traceId, long contributionMs, double percentage) {
        criticalContributionsMs.add(contributionMs);
        criticalPathPercentages.add(percentage);
        if (percentage >= 25.0 && traceId != null) {
            bottleneckOrErrorTraceIds.add(traceId);
        }
    }

    public void recordAnomalyEvidence(String anomalyTypeName, double deviationZ, double observedVal, double baselineVal) {
        correlatedAnomalyTypes.add(anomalyTypeName);
        if ("LATENCY_SPIKE".equals(anomalyTypeName) || "SPAN_DURATION_ANOMALY".equals(anomalyTypeName)) {
            maxAnomalyZScore = Math.max(maxAnomalyZScore, Math.abs(deviationZ));
            if (observedVal > maxObservedDurationMs) {
                maxObservedDurationMs = observedVal;
            }
            if (baselineVal > 0 && expectedBaselineMs == 0) {
                expectedBaselineMs = baselineVal;
            }
        }
    }

    public void recordBaselineHint(double observedMs, double baselineMs, double zScore) {
        maxObservedDurationMs = Math.max(maxObservedDurationMs, observedMs);
        if (baselineMs > 0) {
            expectedBaselineMs = baselineMs;
        }
        maxAnomalyZScore = Math.max(maxAnomalyZScore, Math.abs(zScore));
    }

    public double averageCriticalPathSharePct() {
        return criticalPathPercentages.stream()
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);
    }

    public double maxCriticalContributionMs() {
        return criticalContributionsMs.stream()
                .mapToLong(Long::longValue)
                .max()
                .orElse(0L);
    }
}
