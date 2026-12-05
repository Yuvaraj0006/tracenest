package com.tracenest.criticalpath.service;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.criticalpath.algorithm.CriticalPathCalculator;
import com.tracenest.criticalpath.analyzer.ExecutionGraphBuilder;
import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse;
import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse.BottleneckItem;
import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse.ParallelExecutionInfo;
import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse.ServiceBottleneck;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.model.*;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * CriticalPathAnalysisService – Orchestrates graph construction, critical path calculation,
 * and bottleneck extraction for distributed traces.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CriticalPathAnalysisService {

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final ExecutionGraphBuilder executionGraphBuilder;
    private final CriticalPathCalculator criticalPathCalculator;

    private record ComputedGraphContext(ExecutionGraph graph, CriticalPathResult result) {}

    /**
     * Compute the critical execution path for a given trace ID.
     *
     * @param traceId distributed trace identifier
     * @return critical path response detailing determining spans, latency contributions, and warnings
     */
    public CriticalPathResponse analyzeCriticalPath(String traceId) {
        return toCriticalPathResponse(computeGraphAndResult(traceId));
    }

    /**
     * Compute critical execution path using pre-loaded {@link TraceEntity} and {@link SpanEntity}
     * records so callers avoid re-querying spans.
     */
    public CriticalPathResponse analyzeCriticalPath(TraceEntity trace, List<SpanEntity> spans) {
        return toCriticalPathResponse(computeGraphAndResult(trace, spans));
    }

    private CriticalPathResponse toCriticalPathResponse(ComputedGraphContext ctx) {
        CriticalPathResult result = ctx.result();

        List<CriticalSpanDto> criticalSpanDtos = result.criticalSpans().stream()
                .map(CriticalSpanDto::fromContribution)
                .toList();

        CriticalSpanContribution bottleneck = result.primaryBottleneck();
        String slowestOperation = bottleneck != null ? bottleneck.node().getOperationName() : null;
        long bottleneckDurationMs = bottleneck != null ? bottleneck.criticalContributionMs() : 0L;
        double bottleneckPct = bottleneck != null ? bottleneck.contributionPercentage() : 0.0;

        List<String> combinedWarnings = combineWarnings(ctx.graph(), result);

        return new CriticalPathResponse(
                ctx.graph().traceId(),
                result.totalTraceDurationMs(),
                result.criticalPathDurationMs(),
                criticalSpanDtos,
                result.slowestService(),
                slowestOperation,
                bottleneckDurationMs,
                bottleneckPct,
                combinedWarnings,
                result.sequentialSpanIds(),
                result.parallelSpanIds(),
                result.serviceLatencyContributionsMs()
        );
    }

    /**
     * Identify and rank operation-level and service-level latency bottlenecks
     * alongside sequential vs. parallel execution breakdowns.
     *
     * @param traceId distributed trace identifier
     * @return bottleneck analysis response
     */
    public BottleneckAnalysisResponse analyzeBottlenecks(String traceId) {
        ComputedGraphContext ctx = computeGraphAndResult(traceId);
        ExecutionGraph graph = ctx.graph();
        CriticalPathResult result = ctx.result();

        List<BottleneckItem> bottleneckItems = result.criticalSpans().stream()
                .sorted(Comparator.comparingLong(CriticalSpanContribution::criticalContributionMs).reversed()
                        .thenComparing(c -> c.node().getEffectiveDurationMs(), Comparator.reverseOrder())
                        .thenComparing(c -> c.node().getSpanId()))
                .map(this::toBottleneckItem)
                .toList();

        BottleneckItem primaryBottleneck = bottleneckItems.isEmpty() ? null : bottleneckItems.get(0);

        Map<String, Integer> criticalSpanCountByService = result.criticalSpans().stream()
                .collect(Collectors.groupingBy(
                        c -> c.node().getServiceName(),
                        Collectors.collectingAndThen(Collectors.counting(), Long::intValue)
                ));

        long criticalTotalMs = result.criticalPathDurationMs();
        List<ServiceBottleneck> serviceBottlenecks = result.serviceLatencyContributionsMs().entrySet().stream()
                .map(entry -> {
                    double pct = criticalTotalMs > 0
                            ? ExecutionTimeAnalyzer.roundToTwoDecimals((entry.getValue() * 100.0) / criticalTotalMs)
                            : 0.0;
                    return new ServiceBottleneck(
                            entry.getKey(),
                            entry.getValue(),
                            pct,
                            criticalSpanCountByService.getOrDefault(entry.getKey(), 0)
                    );
                })
                .toList();

        Set<String> criticalNodeKeys = result.criticalSpans().stream()
                .map(c -> c.node().getNodeKey())
                .collect(Collectors.toSet());

        List<ParallelExecutionInfo> parallelInfos = graph.allNodes().stream()
                .filter(node -> !node.isDuplicate() && node.getExecutionMode() == ExecutionMode.PARALLEL)
                .map(node -> new ParallelExecutionInfo(
                        node.getSpanId(),
                        node.getServiceName(),
                        node.getOperationName(),
                        node.getEffectiveDurationMs(),
                        criticalNodeKeys.contains(node.getNodeKey()),
                        node.getParallelWithSpanIds()
                ))
                .toList();

        return new BottleneckAnalysisResponse(
                graph.traceId(),
                result.totalTraceDurationMs(),
                criticalTotalMs,
                primaryBottleneck,
                bottleneckItems,
                serviceBottlenecks,
                result.sequentialSpanIds(),
                parallelInfos,
                result.parallelWorkShadowedMs(),
                combineWarnings(graph, result)
        );
    }

    private ComputedGraphContext computeGraphAndResult(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("Trace ID must not be blank");
        }

        String normalizedTraceId = traceId.trim();
        TraceEntity trace = traceRepository.findByTraceId(normalizedTraceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Trace with ID '%s' not found".formatted(normalizedTraceId)
                ));

        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(normalizedTraceId);
        return computeGraphAndResult(trace, spans);
    }

    private ComputedGraphContext computeGraphAndResult(TraceEntity trace, List<SpanEntity> spans) {
        if (trace == null) {
            throw new IllegalArgumentException("Trace must not be null");
        }
        List<SpanEntity> safeSpans = spans != null ? spans : List.of();
        ExecutionGraph graph = executionGraphBuilder.buildGraph(trace, safeSpans);
        CriticalPathResult result = criticalPathCalculator.calculate(graph);
        return new ComputedGraphContext(graph, result);
    }

    private BottleneckItem toBottleneckItem(CriticalSpanContribution contribution) {
        SpanGraphNode node = contribution.node();
        double pct = contribution.contributionPercentage();
        return new BottleneckItem(
                node.getSpanId(),
                node.getServiceName(),
                node.getOperationName(),
                contribution.criticalContributionMs(),
                node.getEffectiveDurationMs(),
                pct,
                classifySeverity(pct),
                node.getExecutionMode()
        );
    }

    private String classifySeverity(double percentage) {
        if (percentage >= 50.0) {
            return "CRITICAL";
        }
        if (percentage >= 25.0) {
            return "HIGH";
        }
        if (percentage >= 10.0) {
            return "MODERATE";
        }
        return "LOW";
    }

    private List<String> combineWarnings(ExecutionGraph graph, CriticalPathResult result) {
        Set<String> merged = new LinkedHashSet<>(graph.validationWarnings());
        merged.addAll(result.algorithmWarnings());
        return new ArrayList<>(merged);
    }
}
