package com.tracenest.criticalpath.model;

/**
 * CriticalSpanContribution – Internal computation result pairing a graph node on the critical path
 * with its exclusive (non-overlapped) latency contribution.
 */
public record CriticalSpanContribution(
        SpanGraphNode node,
        long criticalContributionMs,
        double contributionPercentage,
        int depth
) {}
