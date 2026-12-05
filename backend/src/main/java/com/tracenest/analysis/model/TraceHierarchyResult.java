package com.tracenest.analysis.model;

import java.util.Collections;
import java.util.List;

/**
 * TraceHierarchyResult – Reconstructed parent-child execution tree and relationship diagnostics.
 */
public record TraceHierarchyResult(
        int totalSpans,
        int rootSpanCount,
        int maxDepth,
        boolean traceComplete,
        List<String> missingParentSpanIds,
        List<String> orphanedSpanIds,
        List<String> relationshipIssues,
        List<SpanHierarchyNode> hierarchy
) {
    public TraceHierarchyResult {
        missingParentSpanIds = missingParentSpanIds != null
                ? Collections.unmodifiableList(missingParentSpanIds)
                : Collections.emptyList();
        orphanedSpanIds = orphanedSpanIds != null
                ? Collections.unmodifiableList(orphanedSpanIds)
                : Collections.emptyList();
        relationshipIssues = relationshipIssues != null
                ? Collections.unmodifiableList(relationshipIssues)
                : Collections.emptyList();
        hierarchy = hierarchy != null
                ? Collections.unmodifiableList(hierarchy)
                : Collections.emptyList();
    }
}
