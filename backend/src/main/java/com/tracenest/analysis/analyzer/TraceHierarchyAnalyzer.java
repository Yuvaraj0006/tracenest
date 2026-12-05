package com.tracenest.analysis.analyzer;

import com.tracenest.analysis.model.ExecutionTimeMetrics;
import com.tracenest.analysis.model.SpanHierarchyNode;
import com.tracenest.analysis.model.TraceHierarchyResult;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * TraceHierarchyAnalyzer – Groups spans by traceId, reconstructs parent-child execution
 * hierarchies, and detects missing parent spans, cycles, or incomplete traces.
 */
@Component
public class TraceHierarchyAnalyzer {

    /**
     * Group a flat collection of spans by traceId while preserving order.
     */
    public Map<String, List<SpanEntity>> groupSpansByTraceId(List<SpanEntity> spans) {
        if (spans == null || spans.isEmpty()) {
            return Collections.emptyMap();
        }
        return spans.stream()
                .filter(span -> span.getTraceId() != null)
                .collect(Collectors.groupingBy(
                        SpanEntity::getTraceId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
    }

    /**
     * Reconstruct parent-child span trees and inspect structural completeness for a single trace.
     */
    public TraceHierarchyResult analyzeHierarchy(
            String traceId,
            List<SpanEntity> rawSpans,
            TraceEntity trace,
            ExecutionTimeMetrics timing,
            ErrorAnalyzer errorAnalyzer
    ) {
        if (rawSpans == null || rawSpans.isEmpty()) {
            return new TraceHierarchyResult(
                    0,
                    0,
                    0,
                    false,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    List.of("No spans recorded for trace '%s'".formatted(traceId)),
                    Collections.emptyList()
            );
        }

        // Sort spans chronologically so child lists and sibling trees are deterministic
        List<SpanEntity> spans = rawSpans.stream()
                .sorted(Comparator.comparing(SpanEntity::getStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SpanEntity::getSpanId, Comparator.nullsLast(String::compareTo)))
                .toList();

        Map<String, SpanEntity> spansById = new LinkedHashMap<>();
        for (SpanEntity span : spans) {
            if (span.getSpanId() != null) {
                spansById.putIfAbsent(span.getSpanId(), span);
            }
        }

        List<SpanEntity> rootSpans = new ArrayList<>();
        List<SpanEntity> orphanSpans = new ArrayList<>();
        Map<String, List<SpanEntity>> childrenByParentId = new LinkedHashMap<>();
        Set<String> missingParentSpanIds = new LinkedHashSet<>();
        List<String> orphanedSpanIds = new ArrayList<>();
        List<String> relationshipIssues = new ArrayList<>();

        for (SpanEntity span : spans) {
            String spanId = span.getSpanId();
            String parentId = span.getParentSpanId();

            if (parentId == null || parentId.isBlank()) {
                rootSpans.add(span);
            } else if (parentId.equals(spanId)) {
                orphanSpans.add(span);
                orphanedSpanIds.add(spanId);
                relationshipIssues.add("Span '%s' references itself as parentSpanId".formatted(spanId));
            } else if (!spansById.containsKey(parentId)) {
                orphanSpans.add(span);
                orphanedSpanIds.add(spanId);
                missingParentSpanIds.add(parentId);
                relationshipIssues.add(
                        "Span '%s' references missing parent span '%s'".formatted(spanId, parentId)
                );
            } else {
                childrenByParentId.computeIfAbsent(parentId, k -> new ArrayList<>()).add(span);
            }
        }

        if (rootSpans.isEmpty()) {
            relationshipIssues.add("No root span found in trace '%s'".formatted(traceId));
        }

        Set<String> visited = new HashSet<>();
        Set<String> orphanIdSet = new HashSet<>(orphanedSpanIds);
        int[] maxDepthHolder = {0};
        List<SpanHierarchyNode> topLevelNodes = new ArrayList<>();

        for (SpanEntity root : rootSpans) {
            topLevelNodes.add(buildNode(
                    root, 0, false, childrenByParentId, visited, new HashSet<>(),
                    trace, timing, errorAnalyzer, maxDepthHolder, relationshipIssues
            ));
        }

        // Attach orphan subtrees at top level so missing-parent branches remain inspectable
        for (SpanEntity orphan : orphanSpans) {
            if (!visited.contains(orphan.getSpanId())) {
                topLevelNodes.add(buildNode(
                        orphan, 0, true, childrenByParentId, visited, new HashSet<>(),
                        trace, timing, errorAnalyzer, maxDepthHolder, relationshipIssues
                ));
            }
        }

        // Break and surface any disconnected parent-child cycles
        for (SpanEntity span : spans) {
            String spanId = span.getSpanId();
            if (spanId != null && !visited.contains(spanId)) {
                orphanedSpanIds.add(spanId);
                orphanIdSet.add(spanId);
                relationshipIssues.add("Cycle detected in parent-child relationship involving span '%s'".formatted(spanId));
                topLevelNodes.add(buildNode(
                        span, 0, true, childrenByParentId, visited, new HashSet<>(),
                        trace, timing, errorAnalyzer, maxDepthHolder, relationshipIssues
                ));
            }
        }

        boolean traceComplete = missingParentSpanIds.isEmpty()
                && orphanIdSet.isEmpty()
                && relationshipIssues.isEmpty()
                && !rootSpans.isEmpty();

        return new TraceHierarchyResult(
                spans.size(),
                rootSpans.size(),
                maxDepthHolder[0],
                traceComplete,
                new ArrayList<>(missingParentSpanIds),
                orphanedSpanIds,
                relationshipIssues,
                topLevelNodes
        );
    }

    private SpanHierarchyNode buildNode(
            SpanEntity span,
            int depth,
            boolean isOrphan,
            Map<String, List<SpanEntity>> childrenByParentId,
            Set<String> visited,
            Set<String> activePath,
            TraceEntity trace,
            ExecutionTimeMetrics timing,
            ErrorAnalyzer errorAnalyzer,
            int[] maxDepthHolder,
            List<String> relationshipIssues
    ) {
        String spanId = span.getSpanId();
        visited.add(spanId);
        activePath.add(spanId);
        maxDepthHolder[0] = Math.max(maxDepthHolder[0], depth);

        List<SpanEntity> childEntities = childrenByParentId.getOrDefault(spanId, Collections.emptyList());
        List<SpanHierarchyNode> childNodes = new ArrayList<>();

        for (SpanEntity child : childEntities) {
            String childId = child.getSpanId();
            if (activePath.contains(childId)) {
                relationshipIssues.add("Cycle detected between spans '%s' and '%s'".formatted(spanId, childId));
                continue;
            }
            if (!visited.contains(childId)) {
                childNodes.add(buildNode(
                        child, depth + 1, false, childrenByParentId, visited, activePath,
                        trace, timing, errorAnalyzer, maxDepthHolder, relationshipIssues
                ));
            }
        }

        activePath.remove(spanId);

        boolean isError = errorAnalyzer.isErrorSpan(span, trace);
        String resolvedStatus = span.getStatus() != null && !span.getStatus().isBlank()
                ? span.getStatus()
                : (isError ? "ERROR" : "OK");
        long durationMs = span.getDurationMs() != null ? Math.max(0L, span.getDurationMs()) : 0L;
        double percentage = timing.spanPercentageBySpanId().getOrDefault(spanId, 0.0);

        return new SpanHierarchyNode(
                spanId,
                span.getParentSpanId(),
                span.getServiceName(),
                span.getOperationName(),
                span.getStartTime(),
                span.getEndTime(),
                durationMs,
                resolvedStatus,
                isError,
                isOrphan,
                depth,
                percentage,
                childNodes
        );
    }
}
