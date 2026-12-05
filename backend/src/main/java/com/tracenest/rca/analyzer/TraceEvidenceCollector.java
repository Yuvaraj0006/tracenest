package com.tracenest.rca.analyzer;

import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.service.TraceAnalysisService;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.rca.model.CandidateMetrics;
import com.tracenest.rca.model.CorrelationResult;
import com.tracenest.rca.model.TraceEvidenceBundle;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * TraceEvidenceCollector – Investigates trace hierarchies, failed dependencies,
 * slow spans, and critical execution paths by reusing Steps 6 & 7 analysis engines.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceEvidenceCollector {

    private final TraceAnalysisService traceAnalysisService;
    private final CriticalPathAnalysisService criticalPathAnalysisService;

    /**
     * Collect structured telemetry evidence across all trace IDs associated with a correlated incident.
     */
    public TraceEvidenceBundle collectEvidence(CorrelationResult correlation) {
        List<String> examinedTraceIds = new ArrayList<>();
        List<TraceAnalysisResponse> traceAnalyses = new ArrayList<>();
        List<CriticalPathResponse> criticalPaths = new ArrayList<>();
        Map<String, CandidateMetrics> candidatesByKey = new LinkedHashMap<>();
        Map<String, Set<String>> serviceDependencies = new LinkedHashMap<>();
        correlation.serviceDependencies().forEach((k, v) -> serviceDependencies.put(k, new LinkedHashSet<>(v)));
        List<String> diagnosticWarnings = new ArrayList<>();
        int failedTraceCount = 0;

        for (String traceId : correlation.candidateTraceIds()) {
            try {
                TraceAnalysisResponse traceAnalysis = traceAnalysisService.analyzeTrace(traceId);
                CriticalPathResponse criticalPath = criticalPathAnalysisService.analyzeCriticalPath(traceId);

                examinedTraceIds.add(traceId);
                traceAnalyses.add(traceAnalysis);
                criticalPaths.add(criticalPath);

                if (traceAnalysis.failedRequest()) {
                    failedTraceCount++;
                }
                diagnosticWarnings.addAll(criticalPath.analysisWarnings());
                if (!traceAnalysis.traceComplete()) {
                    diagnosticWarnings.addAll(traceAnalysis.relationshipIssues());
                }

                // Build parent-child lookup to distinguish leaf failures from propagated upstream errors
                List<SpanAnalysisResponse> spans = traceAnalysis.spans();
                Map<String, List<SpanAnalysisResponse>> childrenByParent = new HashMap<>();
                Map<String, SpanAnalysisResponse> spansById = new HashMap<>();

                for (SpanAnalysisResponse span : spans) {
                    spansById.put(span.spanId(), span);
                    if (span.parentSpanId() != null) {
                        childrenByParent.computeIfAbsent(span.parentSpanId(), k -> new ArrayList<>()).add(span);
                    }
                }

                for (SpanAnalysisResponse span : spans) {
                    if (span.parentSpanId() != null) {
                        SpanAnalysisResponse parent = spansById.get(span.parentSpanId());
                        if (parent != null && !parent.serviceName().equals(span.serviceName())) {
                            serviceDependencies
                                    .computeIfAbsent(parent.serviceName(), k -> new LinkedHashSet<>())
                                    .add(span.serviceName());
                        }
                    }

                    FailingDescendant failingChild = findFailingDescendant(span.spanId(), childrenByParent);
                    CandidateMetrics metrics = candidatesByKey.computeIfAbsent(
                            key(span.serviceName(), span.operationName()),
                            k -> new CandidateMetrics(span.serviceName(), span.operationName())
                    );
                    metrics.recordSpanObservation(
                            traceId,
                            span.durationMs(),
                            span.error(),
                            failingChild != null,
                            failingChild != null ? failingChild.label() : null
                    );
                }

                // Attribute parallel-safe critical path latency shares from Step 7
                for (CriticalSpanDto cpSpan : criticalPath.criticalPathSpans()) {
                    CandidateMetrics metrics = candidatesByKey.computeIfAbsent(
                            key(cpSpan.serviceName(), cpSpan.operationName()),
                            k -> new CandidateMetrics(cpSpan.serviceName(), cpSpan.operationName())
                    );
                    metrics.recordCriticalPathContribution(
                            traceId,
                            cpSpan.criticalContributionMs(),
                            cpSpan.contributionPercentage()
                    );
                }
            } catch (ResourceNotFoundException ex) {
                diagnosticWarnings.add("Referenced trace '%s' was not found during investigation".formatted(traceId));
            } catch (Exception ex) {
                log.warn("Failed inspecting trace {}: {}", traceId, ex.getMessage());
                diagnosticWarnings.add("Partial inspection failure on trace '%s': %s".formatted(traceId, ex.getMessage()));
            }
        }

        // Merge anomaly correlation & deviation scores onto discovered candidates
        attachAnomalySignals(correlation.correlatedAnomalies(), candidatesByKey);

        return new TraceEvidenceBundle(
                examinedTraceIds,
                traceAnalyses,
                criticalPaths,
                candidatesByKey,
                serviceDependencies,
                failedTraceCount,
                diagnosticWarnings.stream().distinct().toList()
        );
    }

    private void attachAnomalySignals(
            List<AnomalyEntity> anomalies,
            Map<String, CandidateMetrics> candidatesByKey
    ) {
        for (AnomalyEntity anomaly : anomalies) {
            String svc = anomaly.getServiceName();
            String op = anomaly.getOperationName();
            double deviation = anomaly.getDeviationScore() != null ? anomaly.getDeviationScore() : 0.0;
            double observed = anomaly.getObservedValue() != null ? anomaly.getObservedValue() : 0.0;
            double baseline = anomaly.getExpectedBaseline() != null ? anomaly.getExpectedBaseline() : 0.0;

            if (op != null && !op.isBlank()) {
                CandidateMetrics target = candidatesByKey.computeIfAbsent(
                        key(svc, op),
                        k -> new CandidateMetrics(svc, op)
                );
                target.recordAnomalyEvidence(anomaly.getAnomalyType().name(), deviation, observed, baseline);
            } else {
                List<CandidateMetrics> matchingServiceCandidates = candidatesByKey.values().stream()
                        .filter(c -> c.getServiceName().equalsIgnoreCase(svc))
                        .toList();

                if (matchingServiceCandidates.isEmpty()) {
                    CandidateMetrics serviceOnly = candidatesByKey.computeIfAbsent(
                            key(svc, "service-level"),
                            k -> new CandidateMetrics(svc, null)
                    );
                    serviceOnly.recordAnomalyEvidence(anomaly.getAnomalyType().name(), deviation, observed, baseline);
                } else {
                    for (CandidateMetrics candidate : matchingServiceCandidates) {
                        candidate.recordAnomalyEvidence(anomaly.getAnomalyType().name(), deviation, observed, baseline);
                    }
                }
            }
        }
    }

    private record FailingDescendant(String label) {}

    private FailingDescendant findFailingDescendant(
            String rootSpanId,
            Map<String, List<SpanAnalysisResponse>> childrenByParent
    ) {
        Deque<SpanAnalysisResponse> queue = new ArrayDeque<>(childrenByParent.getOrDefault(rootSpanId, List.of()));
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            SpanAnalysisResponse child = queue.poll();
            if (!visited.add(child.spanId())) {
                continue;
            }
            if (child.error()) {
                return new FailingDescendant(child.serviceName() + "/" + child.operationName());
            }
            queue.addAll(childrenByParent.getOrDefault(child.spanId(), List.of()));
        }
        return null;
    }

    private String key(String serviceName, String operationName) {
        return serviceName + "::" + (operationName != null ? operationName : "*");
    }
}
