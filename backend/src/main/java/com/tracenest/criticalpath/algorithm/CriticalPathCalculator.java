package com.tracenest.criticalpath.algorithm;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.criticalpath.model.*;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * CriticalPathCalculator – Timestamp-aware, graph-based critical path algorithm.
 *
 * <p><b>Algorithm Overview (Interval-Sweep Critical Path Walk):</b></p>
 * <ol>
 *   <li>Classify sibling spans as {@link ExecutionMode#PARALLEL} when their active execution
 *       intervals {@code [effectiveStartMs, effectiveEndMs]} overlap, or {@link ExecutionMode#SEQUENTIAL}
 *       otherwise.</li>
 *   <li>Starting from the trace root(s), sweep backward from {@code windowEnd} toward {@code windowStart}.</li>
 *   <li>At each step, select the child span that finished closest to {@code cursor} without extending
 *       past {@code cursor} (tie-breaking on longest duration). Overlapping parallel siblings whose
 *       intervals fall behind {@code cursor} are shadowed and excluded from the critical path so
 *       concurrent execution is never double-counted.</li>
 *   <li>Time gaps between consecutive critical children (plus pre-child and post-child intervals)
 *       are attributed exclusively as the parent span's self-latency contribution.</li>
 *   <li>Execute iteratively using an explicit work stack to remain immune to JVM stack overflow
 *       even on very deep trace graphs.</li>
 * </ol>
 */
@Component
public class CriticalPathCalculator {

    private record WorkFrame(SpanGraphNode node, long boundStartMs, long boundEndMs, int depth) {}

    /**
     * Execute critical path analysis on a validated {@link ExecutionGraph}.
     *
     * @param graph validated execution graph
     * @return computed critical path durations, span contributions, sequential/parallel sets, and bottlenecks
     */
    public CriticalPathResult calculate(ExecutionGraph graph) {
        if (graph == null || graph.isEmpty()) {
            return new CriticalPathResult(
                    graph != null ? graph.totalTraceDurationMs() : 0L,
                    0L,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    0L,
                    Collections.emptyMap(),
                    null,
                    null,
                    graph != null ? graph.validationWarnings() : Collections.emptyList()
            );
        }

        List<String> algorithmWarnings = new ArrayList<>();

        // Step 1: Identify sequential vs parallel sibling execution across the graph
        classifyExecutionModes(graph);

        // Collect all primary (non-duplicate) spans into sequential/parallel buckets
        Set<String> sequentialIds = new LinkedHashSet<>();
        Set<String> parallelIds = new LinkedHashSet<>();
        collectPrimaryExecutionModes(graph.rootNodes(), sequentialIds, parallelIds);

        // Step 2: Run iterative interval-sweep critical path walk
        Map<String, Long> contributionByNodeKey = new LinkedHashMap<>();
        Map<String, SpanGraphNode> nodeByKey = new LinkedHashMap<>();
        Map<String, Integer> depthByNodeKey = new LinkedHashMap<>();
        Set<String> criticalNodeKeys = new LinkedHashSet<>();

        Deque<WorkFrame> stack = new ArrayDeque<>();
        List<SpanGraphNode> roots = graph.rootNodes();

        if (roots.size() == 1) {
            SpanGraphNode root = roots.get(0);
            long start = root.getEffectiveStartMs();
            long end = Math.max(start, root.getEffectiveEndMs());
            stack.push(new WorkFrame(root, start, end, 0));
        } else if (roots.size() > 1) {
            // Multiple roots or orphaned branches: sweep across top-level spans without attributing gaps to a virtual root
            List<WorkFrame> criticalRootFrames = selectCriticalSiblings(
                    null, roots, 0L, graph.totalTraceDurationMs(), 0, algorithmWarnings, false
            );
            for (int i = criticalRootFrames.size() - 1; i >= 0; i--) {
                stack.push(criticalRootFrames.get(i));
            }
        }

        while (!stack.isEmpty()) {
            WorkFrame frame = stack.pop();
            SpanGraphNode node = frame.node();
            long wStart = Math.max(node.getEffectiveStartMs(), frame.boundStartMs());
            long wEnd = Math.max(wStart, Math.min(node.getEffectiveEndMs(), frame.boundEndMs()));

            List<WorkFrame> selectedChildren = new ArrayList<>();
            long selfTimeMs = computeSelfTimeAndSelectChildren(
                    node, wStart, wEnd, frame.depth(), selectedChildren, algorithmWarnings
            );

            criticalNodeKeys.add(node.getNodeKey());
            nodeByKey.put(node.getNodeKey(), node);
            depthByNodeKey.put(node.getNodeKey(), frame.depth());
            contributionByNodeKey.merge(node.getNodeKey(), selfTimeMs, Long::sum);

            // Push in reverse chronological order so earliest critical child pops next
            for (int i = selectedChildren.size() - 1; i >= 0; i--) {
                stack.push(selectedChildren.get(i));
            }
        }

        long criticalPathDurationMs = contributionByNodeKey.values().stream()
                .mapToLong(Long::longValue)
                .sum();

        // Step 3: Build ordered CriticalSpanContribution list
        List<CriticalSpanContribution> criticalSpans = new ArrayList<>(criticalNodeKeys.size());
        Map<String, Long> serviceLatencyContributions = new LinkedHashMap<>();

        List<String> orderedKeys = new ArrayList<>(criticalNodeKeys);
        orderedKeys.sort(Comparator.<String>comparingLong(k -> nodeByKey.get(k).getEffectiveStartMs())
                .thenComparingInt(depthByNodeKey::get)
                .thenComparing(k -> nodeByKey.get(k).getSpanId()));

        for (String key : orderedKeys) {
            SpanGraphNode node = nodeByKey.get(key);
            long selfMs = contributionByNodeKey.getOrDefault(key, 0L);
            double pct = criticalPathDurationMs > 0
                    ? ExecutionTimeAnalyzer.roundToTwoDecimals((selfMs * 100.0) / criticalPathDurationMs)
                    : 0.0;
            criticalSpans.add(new CriticalSpanContribution(node, selfMs, pct, depthByNodeKey.get(key)));
            serviceLatencyContributions.merge(node.getServiceName(), selfMs, Long::sum);
        }

        // Step 4: Sort service contributions descending and identify slowest service & bottleneck span
        Map<String, Long> sortedServiceContributions = serviceLatencyContributions.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), e.getValue()), Map::putAll);

        String slowestService = sortedServiceContributions.keySet().stream().findFirst().orElse(null);

        CriticalSpanContribution primaryBottleneck = criticalSpans.stream()
                .max(Comparator.comparingLong(CriticalSpanContribution::criticalContributionMs)
                        .thenComparing(c -> c.node().getEffectiveDurationMs())
                        .thenComparing(c -> c.node().getSpanId(), Comparator.reverseOrder()))
                .orElse(null);

        long parallelShadowedMs = graph.allNodes().stream()
                .filter(n -> !n.isDuplicate() && !criticalNodeKeys.contains(n.getNodeKey()))
                .mapToLong(SpanGraphNode::getEffectiveDurationMs)
                .sum();

        return new CriticalPathResult(
                graph.totalTraceDurationMs(),
                criticalPathDurationMs,
                criticalSpans,
                new ArrayList<>(sequentialIds),
                new ArrayList<>(parallelIds),
                parallelShadowedMs,
                sortedServiceContributions,
                slowestService,
                primaryBottleneck,
                algorithmWarnings
        );
    }

    private long computeSelfTimeAndSelectChildren(
            SpanGraphNode parent,
            long windowStart,
            long windowEnd,
            int depth,
            List<WorkFrame> outSelectedChildren,
            List<String> warnings
    ) {
        List<SpanGraphNode> children = parent.getChildren();
        if (children.isEmpty()) {
            return Math.max(0L, windowEnd - windowStart);
        }

        List<WorkFrame> picked = selectCriticalSiblings(
                parent, children, windowStart, windowEnd, depth + 1, warnings, true
        );
        outSelectedChildren.addAll(picked);

        // Compute parent self-time from uncovered segments inside [windowStart, windowEnd]
        long coveredByChildren = 0L;
        for (WorkFrame childFrame : picked) {
            coveredByChildren += Math.max(0L, childFrame.boundEndMs() - childFrame.boundStartMs());
        }
        return Math.max(0L, (windowEnd - windowStart) - coveredByChildren);
    }

    private List<WorkFrame> selectCriticalSiblings(
            SpanGraphNode parent,
            List<SpanGraphNode> siblings,
            long windowStart,
            long windowEnd,
            int childDepth,
            List<String> warnings,
            boolean warnOnOvershoot
    ) {
        List<SpanGraphNode> sortedDesc = new ArrayList<>(siblings);
        sortedDesc.sort((a, b) -> {
            long endA = Math.min(a.getEffectiveEndMs(), windowEnd);
            long endB = Math.min(b.getEffectiveEndMs(), windowEnd);
            int cmp = Long.compare(endB, endA);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Long.compare(b.getEffectiveDurationMs(), a.getEffectiveDurationMs());
            if (cmp != 0) {
                return cmp;
            }
            return String.valueOf(a.getSpanId()).compareTo(String.valueOf(b.getSpanId()));
        });

        List<WorkFrame> selectedReversed = new ArrayList<>();
        long cursor = windowEnd;

        for (SpanGraphNode child : sortedDesc) {
            if (warnOnOvershoot && parent != null && child.getEffectiveEndMs() > parent.getEffectiveEndMs()) {
                warnings.add(
                        "Child span '%s' ends after parent span '%s' (possible async execution); synchronous critical path clamped to parent window"
                                .formatted(child.getSpanId(), parent.getSpanId())
                );
            }

            long cStart = Math.max(child.getEffectiveStartMs(), windowStart);
            long cEnd = Math.min(child.getEffectiveEndMs(), windowEnd);

            if (cEnd < cStart) {
                continue;
            }
            // Skip spans that fall after cursor (overlapping parallel sibling) or strictly inside an already-picked sibling
            if (cEnd > cursor) {
                continue;
            }
            // Skip zero-duration sibling completely shadowed after cursor already passed it
            if (cStart == cEnd && cEnd < windowStart) {
                continue;
            }

            selectedReversed.add(new WorkFrame(child, cStart, cEnd, childDepth));
            cursor = cStart;
        }

        Collections.reverse(selectedReversed);
        return selectedReversed;
    }

    private void classifyExecutionModes(ExecutionGraph graph) {
        List<SpanGraphNode> roots = graph.rootNodes();
        if (roots.size() == 1) {
            roots.get(0).setExecutionMode(ExecutionMode.ROOT);
        } else if (roots.size() > 1) {
            markSiblingParallelism(roots);
        }

        Deque<SpanGraphNode> queue = new ArrayDeque<>(roots);
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            SpanGraphNode current = queue.poll();
            if (!visited.add(current.getNodeKey())) {
                continue;
            }
            List<SpanGraphNode> children = current.getChildren();
            if (!children.isEmpty()) {
                markSiblingParallelism(children);
                queue.addAll(children);
            }
        }
    }

    private void markSiblingParallelism(List<SpanGraphNode> siblings) {
        for (SpanGraphNode sibling : siblings) {
            if (sibling.getExecutionMode() != ExecutionMode.ROOT) {
                sibling.setExecutionMode(ExecutionMode.SEQUENTIAL);
            }
        }
        for (int i = 0; i < siblings.size(); i++) {
            SpanGraphNode a = siblings.get(i);
            for (int j = i + 1; j < siblings.size(); j++) {
                SpanGraphNode b = siblings.get(j);
                boolean overlaps = a.getEffectiveStartMs() < b.getEffectiveEndMs()
                        && b.getEffectiveStartMs() < a.getEffectiveEndMs();
                if (overlaps) {
                    a.setExecutionMode(ExecutionMode.PARALLEL);
                    b.setExecutionMode(ExecutionMode.PARALLEL);
                    a.getParallelWithSpanIds().add(b.getSpanId());
                    b.getParallelWithSpanIds().add(a.getSpanId());
                }
            }
        }
    }

    private void collectPrimaryExecutionModes(
            List<SpanGraphNode> roots,
            Set<String> sequentialIds,
            Set<String> parallelIds
    ) {
        Deque<SpanGraphNode> queue = new ArrayDeque<>(roots);
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            SpanGraphNode current = queue.poll();
            if (!visited.add(current.getNodeKey())) {
                continue;
            }
            if (current.getExecutionMode() == ExecutionMode.PARALLEL) {
                parallelIds.add(current.getSpanId());
            } else {
                sequentialIds.add(current.getSpanId());
            }
            queue.addAll(current.getChildren());
        }
    }
}
