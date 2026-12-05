package com.tracenest.analysis.model;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * SpanHierarchyNode – Tree representation of a span within a reconstructed trace execution hierarchy.
 */
public record SpanHierarchyNode(
        String spanId,
        String parentSpanId,
        String serviceName,
        String operationName,
        Instant startTime,
        Instant endTime,
        long durationMs,
        String status,
        boolean error,
        boolean orphan,
        int depth,
        double percentageOfTraceDuration,
        List<SpanHierarchyNode> children
) {
    public SpanHierarchyNode {
        children = children != null ? Collections.unmodifiableList(children) : Collections.emptyList();
    }
}
