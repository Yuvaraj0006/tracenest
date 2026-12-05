package com.tracenest.rca.model;

/**
 * ScoredRootCauseCandidate – Transparent score decomposition for an investigated
 * (serviceName, operationName) root cause candidate.
 */
public record ScoredRootCauseCandidate(
        String serviceName,
        String operationName,
        double totalScore,
        double confidenceScore,
        double criticalPathScore,
        double latencyDeviationScore,
        double errorScore,
        double correlationScore,
        double recurrenceScore,
        double avgCriticalPathSharePct,
        int leafErrorCount,
        int propagatedErrorCount,
        int traceAppearances
) {}
