package com.tracenest.criticalpath.model;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * ExecutionGraph – Validated directed acyclic execution graph constructed from persisted spans.
 */
public record ExecutionGraph(
        String traceId,
        Instant traceStartTime,
        Instant traceEndTime,
        long totalTraceDurationMs,
        List<SpanGraphNode> allNodes,
        List<SpanGraphNode> rootNodes,
        List<SpanGraphNode> duplicateNodes,
        List<String> validationWarnings,
        boolean valid
) {
    public ExecutionGraph {
        allNodes = allNodes != null ? Collections.unmodifiableList(allNodes) : Collections.emptyList();
        rootNodes = rootNodes != null ? Collections.unmodifiableList(rootNodes) : Collections.emptyList();
        duplicateNodes = duplicateNodes != null ? Collections.unmodifiableList(duplicateNodes) : Collections.emptyList();
        validationWarnings = validationWarnings != null ? Collections.unmodifiableList(validationWarnings) : Collections.emptyList();
    }

    public boolean isEmpty() {
        return allNodes.isEmpty();
    }
}
