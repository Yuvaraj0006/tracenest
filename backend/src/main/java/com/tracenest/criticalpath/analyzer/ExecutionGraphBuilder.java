package com.tracenest.criticalpath.analyzer;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.analysis.model.ExecutionTimeMetrics;
import com.tracenest.criticalpath.model.ExecutionGraph;
import com.tracenest.criticalpath.model.ExecutionMode;
import com.tracenest.criticalpath.model.SpanGraphNode;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * ExecutionGraphBuilder – Constructs and validates a directed acyclic span graph
 * from persisted TraceEntity and SpanEntity records without silently discarding invalid data.
 */
@Component
@RequiredArgsConstructor
public class ExecutionGraphBuilder {

    private static final Comparator<SpanGraphNode> NODE_CHRONOLOGICAL_ORDER =
            Comparator.comparingLong(SpanGraphNode::getEffectiveStartMs)
                    .thenComparingLong(SpanGraphNode::getEffectiveEndMs)
                    .thenComparing(SpanGraphNode::getNodeKey, Comparator.nullsLast(String::compareTo));

    private final ExecutionTimeAnalyzer executionTimeAnalyzer;

    /**
     * Build and validate the span execution graph for a trace.
     *
     * @param trace persisted root trace metadata
     * @param spans persisted spans belonging to the trace
     * @return validated ExecutionGraph containing root entry nodes, all nodes, and diagnostics
     */
    public ExecutionGraph buildGraph(TraceEntity trace, List<SpanEntity> spans) {
        String traceId = trace != null ? trace.getTraceId() : "unknown";
        ExecutionTimeMetrics baselineTiming = executionTimeAnalyzer.analyze(trace, spans);

        if (spans == null || spans.isEmpty()) {
            List<String> warnings = List.of(
                    "Trace '%s' contains no spans; critical path analysis cannot identify span bottlenecks"
                            .formatted(traceId)
            );
            Instant fallbackInstant = trace != null && trace.getTimestamp() != null ? trace.getTimestamp() : Instant.EPOCH;
            return new ExecutionGraph(
                    traceId,
                    fallbackInstant,
                    fallbackInstant.plusMillis(baselineTiming.totalTraceDurationMs()),
                    baselineTiming.totalTraceDurationMs(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    warnings,
                    false
            );
        }

        List<String> warnings = new ArrayList<>();
        List<SpanGraphNode> allNodes = new ArrayList<>(spans.size());
        List<SpanGraphNode> duplicateNodes = new ArrayList<>();
        Map<String, SpanGraphNode> primaryNodesBySpanId = new LinkedHashMap<>();

        Instant traceAnchor = resolveTraceAnchor(trace, spans);
        int syntheticCounter = 0;

        // Pass 1: Materialize nodes, normalize timestamps/durations, and preserve duplicate span IDs
        for (SpanEntity entity : spans) {
            String rawSpanId = entity.getSpanId();
            boolean missingSpanId = rawSpanId == null || rawSpanId.isBlank();
            String effectiveSpanId = missingSpanId ? "<missing-span-" + (++syntheticCounter) + ">" : rawSpanId;
            boolean isDuplicate = !missingSpanId && primaryNodesBySpanId.containsKey(effectiveSpanId);

            String nodeKey = isDuplicate
                    ? effectiveSpanId + "#dup-" + (++syntheticCounter)
                    : effectiveSpanId;

            SpanGraphNode node = new SpanGraphNode(
                    nodeKey,
                    effectiveSpanId,
                    entity.getParentSpanId(),
                    entity.getServiceName() != null ? entity.getServiceName() : "unknown-service",
                    entity.getOperationName() != null ? entity.getOperationName() : "unknown-operation",
                    entity.getStartTime(),
                    entity.getEndTime(),
                    entity.getDurationMs(),
                    entity.getStatus()
            );

            if (missingSpanId) {
                node.setValidTimestamps(false);
                String msg = "Span record '%s' is missing a spanId; assigned synthetic node key '%s'"
                        .formatted(entity.getId(), nodeKey);
                node.addWarning(msg);
                warnings.add(msg);
            }

            if (isDuplicate) {
                node.setDuplicate(true);
                String msg = "Duplicate spanId '%s' detected for operation '%s'; preserved as '%s' without discarding"
                        .formatted(effectiveSpanId, node.getOperationName(), nodeKey);
                node.addWarning(msg);
                warnings.add(msg);
                duplicateNodes.add(node);
            } else {
                primaryNodesBySpanId.put(effectiveSpanId, node);
            }

            normalizeTimestampsAndDuration(node, traceAnchor, warnings);
            allNodes.add(node);
        }

        // Shift offsets cleanly if any inferred startTime precedes traceAnchor
        long minStartMs = allNodes.stream()
                .mapToLong(SpanGraphNode::getEffectiveStartMs)
                .min()
                .orElse(0L);
        if (minStartMs < 0L) {
            long shift = -minStartMs;
            traceAnchor = traceAnchor.minusMillis(shift);
            for (SpanGraphNode node : allNodes) {
                node.setEffectiveStartMs(node.getEffectiveStartMs() + shift);
                node.setEffectiveEndMs(node.getEffectiveEndMs() + shift);
            }
        }

        // Pass 2: Establish parent-child edges among primary nodes while detecting orphans & self-loops
        List<SpanGraphNode> rootNodes = new ArrayList<>();
        Set<String> brokenEdges = new HashSet<>();

        for (SpanGraphNode node : primaryNodesBySpanId.values()) {
            String parentId = node.getParentSpanId();
            if (parentId == null || parentId.isBlank()) {
                node.setExecutionMode(ExecutionMode.ROOT);
                rootNodes.add(node);
            } else if (parentId.equals(node.getSpanId())) {
                node.setInCycle(true);
                node.setOrphan(true);
                String msg = "Circular self-reference detected: span '%s' declares itself as parentSpanId"
                        .formatted(node.getSpanId());
                node.addWarning(msg);
                warnings.add(msg);
                brokenEdges.add(node.getNodeKey());
                rootNodes.add(node);
            } else if (!primaryNodesBySpanId.containsKey(parentId)) {
                node.setOrphan(true);
                String msg = "Span '%s' (%s/%s) references missing parent span '%s'"
                        .formatted(node.getSpanId(), node.getServiceName(), node.getOperationName(), parentId);
                node.addWarning(msg);
                warnings.add(msg);
                rootNodes.add(node);
            } else {
                SpanGraphNode parent = primaryNodesBySpanId.get(parentId);
                parent.addChild(node);
            }
        }

        // Pass 3: Detect and break any multi-node parent-child cycles via 3-color DFS
        detectAndBreakCycles(primaryNodesBySpanId.values(), rootNodes, brokenEdges, warnings);

        // Pass 4: Sort children deterministically and detect overlapping parallel siblings
        for (SpanGraphNode parent : primaryNodesBySpanId.values()) {
            parent.sortChildren(NODE_CHRONOLOGICAL_ORDER);
        }
        rootNodes.sort(NODE_CHRONOLOGICAL_ORDER);

        long maxEndMs = allNodes.stream()
                .mapToLong(SpanGraphNode::getEffectiveEndMs)
                .max()
                .orElse(0L);

        long totalDurationMs = Math.max(baselineTiming.totalTraceDurationMs(), maxEndMs);
        Instant traceEnd = traceAnchor.plusMillis(totalDurationMs);

        if (rootNodes.isEmpty() && !allNodes.isEmpty()) {
            warnings.add("Trace '%s' has no explicit root span".formatted(traceId));
        }

        boolean valid = warnings.isEmpty();
        return new ExecutionGraph(
                traceId,
                traceAnchor,
                traceEnd,
                totalDurationMs,
                allNodes,
                rootNodes,
                duplicateNodes,
                warnings,
                valid
        );
    }

    private Instant resolveTraceAnchor(TraceEntity trace, List<SpanEntity> spans) {
        return spans.stream()
                .map(SpanEntity::getStartTime)
                .filter(Objects::nonNull)
                .min(Instant::compareTo)
                .orElseGet(() -> trace != null && trace.getTimestamp() != null ? trace.getTimestamp() : Instant.EPOCH);
    }

    private void normalizeTimestampsAndDuration(
            SpanGraphNode node,
            Instant traceAnchor,
            List<String> graphWarnings
    ) {
        Instant start = node.getRawStartTime();
        Instant end = node.getRawEndTime();
        Long rawDuration = node.getRawDurationMs();

        boolean durationValid = rawDuration != null && rawDuration >= 0L;
        if (!durationValid) {
            node.setValidDuration(false);
            String msg = "Span '%s' has invalid durationMs (%s); deriving from timestamps"
                    .formatted(node.getSpanId(), rawDuration);
            node.addWarning(msg);
            graphWarnings.add(msg);
        }

        long fallbackDuration = durationValid ? rawDuration : 0L;

        if (start == null && end == null) {
            node.setValidTimestamps(false);
            String msg = "Span '%s' is missing both startTime and endTime; anchored at trace start"
                    .formatted(node.getSpanId());
            node.addWarning(msg);
            graphWarnings.add(msg);
            start = traceAnchor;
            end = traceAnchor.plusMillis(fallbackDuration);
        } else if (start == null) {
            node.setValidTimestamps(false);
            String msg = "Span '%s' has incomplete timestamps (startTime is null); inferred from endTime - duration"
                    .formatted(node.getSpanId());
            node.addWarning(msg);
            graphWarnings.add(msg);
            start = end.minusMillis(fallbackDuration);
        } else if (end == null) {
            node.setValidTimestamps(false);
            String msg = "Span '%s' has incomplete timestamps (endTime is null); inferred from startTime + duration"
                    .formatted(node.getSpanId());
            node.addWarning(msg);
            graphWarnings.add(msg);
            end = start.plusMillis(fallbackDuration);
        } else if (end.isBefore(start)) {
            node.setValidTimestamps(false);
            String msg = "Span '%s' has inverted timestamps (endTime %s is before startTime %s); clamped using duration"
                    .formatted(node.getSpanId(), end, start);
            node.addWarning(msg);
            graphWarnings.add(msg);
            end = start.plusMillis(fallbackDuration);
        }

        long computedDeltaMs = Math.max(0L, Duration.between(start, end).toMillis());
        long effectiveDuration = durationValid ? Math.max(rawDuration, computedDeltaMs) : computedDeltaMs;

        // Keep effective end consistent with resolved effective duration
        if (computedDeltaMs == 0L && effectiveDuration > 0L) {
            end = start.plusMillis(effectiveDuration);
        }

        long startOffsetMs = Duration.between(traceAnchor, start).toMillis();
        long endOffsetMs = Duration.between(traceAnchor, end).toMillis();
        if (endOffsetMs < startOffsetMs) {
            endOffsetMs = startOffsetMs + effectiveDuration;
        }

        node.setEffectiveStartTime(start);
        node.setEffectiveEndTime(end);
        node.setEffectiveStartMs(startOffsetMs);
        node.setEffectiveEndMs(endOffsetMs);
        node.setEffectiveDurationMs(effectiveDuration);
    }

    private void detectAndBreakCycles(
            Collection<SpanGraphNode> primaryNodes,
            List<SpanGraphNode> rootNodes,
            Set<String> brokenEdges,
            List<String> warnings
    ) {
        // State: 0 = unvisited, 1 = visiting (on current stack), 2 = visited
        Map<String, Integer> state = new HashMap<>();

        // Start traversal from known roots first, then any disconnected components
        List<SpanGraphNode> traversalOrder = new ArrayList<>(rootNodes);
        traversalOrder.addAll(primaryNodes);

        for (SpanGraphNode startNode : traversalOrder) {
            if (state.getOrDefault(startNode.getNodeKey(), 0) != 0) {
                continue;
            }

            boolean disconnectedComponent = !rootNodes.contains(startNode);
            Deque<SpanGraphNode> stack = new ArrayDeque<>();
            Deque<Integer> childIndices = new ArrayDeque<>();

            stack.push(startNode);
            childIndices.push(0);
            state.put(startNode.getNodeKey(), 1);

            while (!stack.isEmpty()) {
                SpanGraphNode current = stack.peek();
                int idx = childIndices.pop();
                List<SpanGraphNode> children = current.getChildren();

                if (idx < children.size()) {
                    childIndices.push(idx + 1);
                    SpanGraphNode next = children.get(idx);
                    int nextState = state.getOrDefault(next.getNodeKey(), 0);

                    if (nextState == 1) {
                        // Back-edge discovered -> flag cycle and detach parent link cleanly
                        next.setInCycle(true);
                        current.setInCycle(true);
                        String msg = "Circular relationship detected: '%s' -> '%s'; cycle edge broken for DAG analysis"
                                .formatted(current.getSpanId(), next.getSpanId());
                        next.addWarning(msg);
                        warnings.add(msg);
                        brokenEdges.add(next.getNodeKey());
                    } else if (nextState == 0) {
                        state.put(next.getNodeKey(), 1);
                        stack.push(next);
                        childIndices.push(0);
                    }
                } else {
                    state.put(current.getNodeKey(), 2);
                    stack.pop();
                }
            }

            if (disconnectedComponent && !rootNodes.contains(startNode)) {
                startNode.setOrphan(true);
                rootNodes.add(startNode);
            }
        }

        if (!brokenEdges.isEmpty()) {
            // Remove broken cycle back-edges from parent child lists and promote detached targets if needed
            for (SpanGraphNode node : primaryNodes) {
                List<SpanGraphNode> cleanedChildren = new ArrayList<>();
                boolean modified = false;
                for (SpanGraphNode child : node.getChildren()) {
                    if (!brokenEdges.contains(child.getNodeKey())) {
                        cleanedChildren.add(child);
                    } else {
                        modified = true;
                        if (!rootNodes.contains(child)) {
                            child.setOrphan(true);
                            rootNodes.add(child);
                        }
                    }
                }
                if (modified) {
                    node.replaceChildren(cleanedChildren);
                }
            }
        }
    }
}
