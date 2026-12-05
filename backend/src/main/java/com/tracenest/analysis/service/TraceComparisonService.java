package com.tracenest.analysis.service;

import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.dto.TraceComparisonResponse;
import com.tracenest.analysis.dto.TraceComparisonResponse.*;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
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
 * TraceComparisonService – Compares two stored distributed traces across wall-clock duration,
 * per-service total span time, operation timings, span counts, failures, error messages,
 * critical paths, and produces a deterministic evidence-based summary grounded solely in
 * persisted telemetry.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TraceComparisonService {

    public static final String ATTRIBUTION_CRITICAL_PATH = "critical-path ms";
    public static final String ATTRIBUTION_TOTAL_SPAN_TIME = "total span time ms";
    public static final String PARALLEL_SPAN_NOTE =
            "Service total span time sums individual span durations per service, including overlapping parallel spans, so summed service totals may exceed end-to-end wall-clock request duration.";

    private static final int MAX_TRACE_ID_LENGTH = 64;
    private static final String VERDICT_REGRESSION = "REGRESSION";
    private static final String VERDICT_IMPROVEMENT = "IMPROVEMENT";
    private static final String VERDICT_UNCHANGED = "UNCHANGED";

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final TraceAnalysisService traceAnalysisService;
    private final CriticalPathAnalysisService criticalPathAnalysisService;

    private record LoadedTrace(
            TraceEntity trace,
            List<SpanEntity> spans,
            TraceAnalysisResponse analysis,
            CriticalPathResponse criticalPath,
            TraceSnapshotSummary summary
    ) {}

    private record AggregatedOpMetrics(
            String serviceName,
            String operationName,
            long durationMs,
            int count,
            long failedCount
    ) {}

    /**
     * Compare baseline Trace A against target Trace B.
     *
     * @param traceIdA baseline trace identifier
     * @param traceIdB target trace identifier
     * @return structured comparison metrics and rule-based evidence summary
     */
    public TraceComparisonResponse compareTraces(String traceIdA, String traceIdB) {
        String idA = validateTraceId(traceIdA, "traceA");
        String idB = validateTraceId(traceIdB, "traceB");

        LoadedTrace bundleA = loadTraceBundle(idA);
        LoadedTrace bundleB = loadTraceBundle(idB);

        DurationComparison durationComp = compareDurations(
                bundleA.summary().totalDurationMs(),
                bundleB.summary().totalDurationMs()
        );
        CountComparison spanCountComp = compareCounts(
                bundleA.summary().spanCount(),
                bundleB.summary().spanCount(),
                "INCREASED",
                "REDUCED"
        );
        CountComparison failedSpanComp = compareCounts(
                bundleA.summary().failedSpanCount(),
                bundleB.summary().failedSpanCount(),
                VERDICT_REGRESSION,
                VERDICT_IMPROVEMENT
        );

        CriticalPathComparison criticalPathComp = compareCriticalPaths(bundleA.criticalPath(), bundleB.criticalPath());

        boolean useCriticalPathAttribution = hasCriticalContributions(bundleA) && hasCriticalContributions(bundleB);
        String attributionMetric = useCriticalPathAttribution
                ? ATTRIBUTION_CRITICAL_PATH
                : ATTRIBUTION_TOTAL_SPAN_TIME;

        List<ServiceLatencyDiff> serviceBreakdown = compareServices(bundleA, bundleB, attributionMetric, useCriticalPathAttribution);
        List<ServiceLatencyDiff> regressionContributors = serviceBreakdown.stream()
                .filter(s -> s.attributedDeltaMs() > 0)
                .sorted(Comparator.comparingLong(ServiceLatencyDiff::attributedDeltaMs).reversed()
                        .thenComparing(ServiceLatencyDiff::serviceName))
                .toList();

        List<OperationDiff> operationDiffs = compareOperations(bundleA.spans(), bundleB.spans());
        ErrorComparison errorComparison = compareErrors(bundleA.summary(), bundleB.summary());

        ComparisonInsight insights = buildEvidenceBasedSummary(
                bundleA,
                bundleB,
                attributionMetric,
                durationComp,
                spanCountComp,
                failedSpanComp,
                criticalPathComp,
                serviceBreakdown,
                regressionContributors,
                operationDiffs,
                errorComparison
        );

        return new TraceComparisonResponse(
                bundleA.summary().traceId(),
                bundleB.summary().traceId(),
                attributionMetric,
                PARALLEL_SPAN_NOTE,
                bundleA.summary(),
                bundleB.summary(),
                durationComp,
                spanCountComp,
                failedSpanComp,
                criticalPathComp,
                serviceBreakdown,
                regressionContributors,
                operationDiffs,
                errorComparison,
                insights
        );
    }

    private String validateTraceId(String raw, String paramName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(paramName + " must not be blank");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_TRACE_ID_LENGTH) {
            throw new IllegalArgumentException(
                    paramName + " must not exceed " + MAX_TRACE_ID_LENGTH + " characters"
            );
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                throw new IllegalArgumentException(paramName + " contains invalid characters");
            }
        }
        return trimmed;
    }

    private LoadedTrace loadTraceBundle(String traceId) {
        TraceEntity trace = traceRepository.findByTraceId(traceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Trace with ID '%s' not found".formatted(traceId)
                ));

        // Load spans ONCE per trace and pass pre-loaded records into analysis & critical path services
        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(traceId);
        TraceAnalysisResponse analysis = traceAnalysisService.analyzeTrace(trace, spans);
        CriticalPathResponse criticalPath = criticalPathAnalysisService.analyzeCriticalPath(trace, spans);

        List<FailedSpanDetail> failedSpans = spans.stream()
                .filter(TraceComparisonService::isFailedSpan)
                .map(span -> new FailedSpanDetail(
                        span.getSpanId(),
                        span.getServiceName(),
                        span.getOperationName(),
                        safeDuration(span.getDurationMs()),
                        span.getStatus(),
                        cleanText(span.getErrorMessage())
                ))
                .toList();

        List<String> errorMessages = failedSpans.stream()
                .map(FailedSpanDetail::errorMessage)
                .filter(msg -> msg != null && !msg.isBlank())
                .distinct()
                .toList();

        long totalDurationMs = analysis.totalDurationMs();
        long cpDurationMs = criticalPath.criticalPathDurationMs();
        double cpRatioPct = totalDurationMs > 0
                ? roundOneDecimal((cpDurationMs * 100.0) / totalDurationMs)
                : 0.0;

        String slowestService = firstNonBlank(criticalPath.slowestService(), analysis.slowestService());
        if (slowestService == null) {
            slowestService = trace.getServiceName();
        }

        List<String> warnings = new ArrayList<>();
        if (spans.isEmpty()) {
            warnings.add("No child or root spans were persisted for trace '%s'.".formatted(traceId));
        }
        warnings.addAll(analysis.relationshipIssues());
        warnings.addAll(criticalPath.analysisWarnings());
        List<String> distinctWarnings = warnings.stream().distinct().toList();

        TraceSnapshotSummary summary = new TraceSnapshotSummary(
                trace.getTraceId(),
                trace.getServiceName(),
                trace.getEndpoint(),
                trace.getHttpMethod(),
                trace.getStatusCode(),
                trace.getEnvironment(),
                trace.getTimestamp(),
                totalDurationMs,
                cpDurationMs,
                cpRatioPct,
                spans.size(),
                failedSpans.size(),
                slowestService,
                criticalPath.slowestOperation(),
                criticalPath.bottleneckDurationMs(),
                trace.isDemo(),
                analysis.traceComplete(),
                analysis.serviceExecutionTimeMs(),
                criticalPath.criticalPathSpans(),
                failedSpans,
                errorMessages,
                distinctWarnings
        );

        return new LoadedTrace(trace, spans, analysis, criticalPath, summary);
    }

    private DurationComparison compareDurations(long traceAMs, long traceBMs) {
        long delta = traceBMs - traceAMs;
        Double pct = traceAMs > 0 ? roundOneDecimal((delta * 100.0) / traceAMs) : null;
        String verdict = delta > 0 ? VERDICT_REGRESSION : (delta < 0 ? VERDICT_IMPROVEMENT : VERDICT_UNCHANGED);
        return new DurationComparison(traceAMs, traceBMs, delta, pct, verdict);
    }

    private CountComparison compareCounts(long traceACount, long traceBCount, String positiveVerdict, String negativeVerdict) {
        long delta = traceBCount - traceACount;
        String verdict = delta > 0 ? positiveVerdict : (delta < 0 ? negativeVerdict : VERDICT_UNCHANGED);
        return new CountComparison(traceACount, traceBCount, delta, verdict);
    }

    private CriticalPathComparison compareCriticalPaths(CriticalPathResponse cpA, CriticalPathResponse cpB) {
        long durA = cpA.criticalPathDurationMs();
        long durB = cpB.criticalPathDurationMs();
        long delta = durB - durA;
        Double pct = durA > 0 ? roundOneDecimal((delta * 100.0) / durA) : null;
        String verdict = delta > 0 ? VERDICT_REGRESSION : (delta < 0 ? VERDICT_IMPROVEMENT : VERDICT_UNCHANGED);

        String svcA = cpA.slowestService();
        String svcB = cpB.slowestService();
        String opA = cpA.slowestOperation();
        String opB = cpB.slowestOperation();
        boolean shifted = !Objects.equals(svcA, svcB) || !Objects.equals(opA, opB);

        return new CriticalPathComparison(
                durA,
                durB,
                delta,
                pct,
                verdict,
                svcA,
                svcB,
                opA,
                opB,
                shifted,
                formatCriticalChain(cpA.criticalPathSpans()),
                formatCriticalChain(cpB.criticalPathSpans())
        );
    }

    private List<ServiceLatencyDiff> compareServices(
            LoadedTrace bundleA,
            LoadedTrace bundleB,
            String attributionMetric,
            boolean useCriticalPathAttribution
    ) {
        Map<String, List<SpanEntity>> spansByServiceA = groupSpansByService(bundleA.spans());
        Map<String, List<SpanEntity>> spansByServiceB = groupSpansByService(bundleB.spans());
        Map<String, Long> totalSpanA = bundleA.analysis().serviceExecutionTimeMs();
        Map<String, Long> totalSpanB = bundleB.analysis().serviceExecutionTimeMs();
        Map<String, Long> critA = bundleA.criticalPath().serviceLatencyContributionsMs();
        Map<String, Long> critB = bundleB.criticalPath().serviceLatencyContributionsMs();

        Set<String> allServices = new LinkedHashSet<>();
        allServices.addAll(totalSpanA.keySet());
        allServices.addAll(totalSpanB.keySet());
        allServices.addAll(critA.keySet());
        allServices.addAll(critB.keySet());
        allServices.addAll(spansByServiceA.keySet());
        allServices.addAll(spansByServiceB.keySet());

        // Compute the consistent denominator across all services for the ONE chosen attribution metric
        long totalPositiveAttributionDelta = allServices.stream()
                .mapToLong(svc -> {
                    long aVal = useCriticalPathAttribution ? critA.getOrDefault(svc, 0L) : totalSpanA.getOrDefault(svc, 0L);
                    long bVal = useCriticalPathAttribution ? critB.getOrDefault(svc, 0L) : totalSpanB.getOrDefault(svc, 0L);
                    return Math.max(0L, bVal - aVal);
                })
                .sum();

        List<ServiceLatencyDiff> diffs = new ArrayList<>();
        for (String svc : allServices) {
            long spanAMs = totalSpanA.getOrDefault(svc, 0L);
            long spanBMs = totalSpanB.getOrDefault(svc, 0L);
            long spanDeltaMs = spanBMs - spanAMs;
            Double spanDeltaPct = spanAMs > 0 ? roundOneDecimal((spanDeltaMs * 100.0) / spanAMs) : null;

            long critMsA = critA.getOrDefault(svc, 0L);
            long critMsB = critB.getOrDefault(svc, 0L);
            long critDeltaMs = critMsB - critMsA;

            long attrAMs = useCriticalPathAttribution ? critMsA : spanAMs;
            long attrBMs = useCriticalPathAttribution ? critMsB : spanBMs;
            long attrDeltaMs = attrBMs - attrAMs;

            List<SpanEntity> listA = spansByServiceA.getOrDefault(svc, List.of());
            List<SpanEntity> listB = spansByServiceB.getOrDefault(svc, List.of());
            long failedA = listA.stream().filter(TraceComparisonService::isFailedSpan).count();
            long failedB = listB.stream().filter(TraceComparisonService::isFailedSpan).count();

            boolean inA = totalSpanA.containsKey(svc) || !listA.isEmpty();
            boolean inB = totalSpanB.containsKey(svc) || !listB.isEmpty();

            String verdict;
            if (!inA && inB) {
                verdict = "ADDED";
            } else if (inA && !inB) {
                verdict = "REMOVED";
            } else if (attrDeltaMs > 0) {
                verdict = VERDICT_REGRESSION;
            } else if (attrDeltaMs < 0) {
                verdict = VERDICT_IMPROVEMENT;
            } else {
                verdict = VERDICT_UNCHANGED;
            }

            double sharePct = 0.0;
            if (attrDeltaMs > 0 && totalPositiveAttributionDelta > 0) {
                sharePct = roundOneDecimal((attrDeltaMs * 100.0) / totalPositiveAttributionDelta);
            }

            diffs.add(new ServiceLatencyDiff(
                    svc,
                    spanAMs,
                    spanBMs,
                    spanDeltaMs,
                    spanDeltaPct,
                    critMsA,
                    critMsB,
                    critDeltaMs,
                    attributionMetric,
                    attrAMs,
                    attrBMs,
                    attrDeltaMs,
                    sharePct,
                    listA.size(),
                    listB.size(),
                    failedA,
                    failedB,
                    verdict
            ));
        }

        diffs.sort(Comparator.comparingLong(ServiceLatencyDiff::attributedDeltaMs).reversed()
                .thenComparing(Comparator.comparingLong(ServiceLatencyDiff::totalSpanTimeDeltaMs).reversed())
                .thenComparing(ServiceLatencyDiff::serviceName));
        return diffs;
    }

    private static boolean hasCriticalContributions(LoadedTrace trace) {
        return !trace.criticalPath().serviceLatencyContributionsMs().isEmpty();
    }

    private List<OperationDiff> compareOperations(List<SpanEntity> spansA, List<SpanEntity> spansB) {
        Map<String, AggregatedOpMetrics> aggA = aggregateOperations(spansA);
        Map<String, AggregatedOpMetrics> aggB = aggregateOperations(spansB);

        Set<String> allKeys = new LinkedHashSet<>();
        allKeys.addAll(aggA.keySet());
        allKeys.addAll(aggB.keySet());

        List<OperationDiff> result = new ArrayList<>();
        for (String key : allKeys) {
            AggregatedOpMetrics a = aggA.get(key);
            AggregatedOpMetrics b = aggB.get(key);
            String serviceName = a != null ? a.serviceName() : b.serviceName();
            String operationName = a != null ? a.operationName() : b.operationName();
            long msA = a != null ? a.durationMs() : 0L;
            long msB = b != null ? b.durationMs() : 0L;
            long deltaMs = msB - msA;
            Double pct = msA > 0 ? roundOneDecimal((deltaMs * 100.0) / msA) : null;

            String verdict;
            if (a == null) {
                verdict = "ADDED";
            } else if (b == null) {
                verdict = "REMOVED";
            } else if (deltaMs > 0) {
                verdict = VERDICT_REGRESSION;
            } else if (deltaMs < 0) {
                verdict = VERDICT_IMPROVEMENT;
            } else {
                verdict = VERDICT_UNCHANGED;
            }

            result.add(new OperationDiff(
                    serviceName,
                    operationName,
                    msA,
                    msB,
                    deltaMs,
                    pct,
                    a != null ? a.count() : 0,
                    b != null ? b.count() : 0,
                    a != null ? a.failedCount() : 0L,
                    b != null ? b.failedCount() : 0L,
                    verdict
            ));
        }

        result.sort(Comparator.comparingLong((OperationDiff op) -> Math.abs(op.deltaMs())).reversed()
                .thenComparing(OperationDiff::serviceName)
                .thenComparing(OperationDiff::operationName));
        return result;
    }

    private ErrorComparison compareErrors(TraceSnapshotSummary sumA, TraceSnapshotSummary sumB) {
        Set<String> msgsA = new LinkedHashSet<>(sumA.errorMessages());
        Set<String> msgsB = new LinkedHashSet<>(sumB.errorMessages());

        List<String> newErrors = msgsB.stream().filter(m -> !msgsA.contains(m)).toList();
        List<String> resolvedErrors = msgsA.stream().filter(m -> !msgsB.contains(m)).toList();
        List<String> commonErrors = msgsB.stream().filter(msgsA::contains).toList();

        return new ErrorComparison(
                sumA.failedSpanCount(),
                sumB.failedSpanCount(),
                newErrors,
                resolvedErrors,
                commonErrors,
                sumA.failedSpans(),
                sumB.failedSpans()
        );
    }

    private ComparisonInsight buildEvidenceBasedSummary(
            LoadedTrace bundleA,
            LoadedTrace bundleB,
            String attributionMetric,
            DurationComparison durationComp,
            CountComparison spanCountComp,
            CountComparison failedSpanComp,
            CriticalPathComparison cpComp,
            List<ServiceLatencyDiff> serviceBreakdown,
            List<ServiceLatencyDiff> regressionContributors,
            List<OperationDiff> operationDiffs,
            ErrorComparison errorComp
    ) {
        TraceSnapshotSummary a = bundleA.summary();
        TraceSnapshotSummary b = bundleB.summary();

        List<String> findings = new ArrayList<>();
        List<EvidenceItem> evidence = new ArrayList<>();
        List<String> limitations = new ArrayList<>();

        boolean sameTrace = a.traceId().equals(b.traceId());
        if (sameTrace) {
            limitations.add("Both Trace A and Trace B reference the same trace ID ('%s'), so all measured deltas are zero."
                    .formatted(a.traceId()));
            return new ComparisonInsight(
                    VERDICT_UNCHANGED,
                    "HIGH",
                    "Identical trace selected for both baseline and target",
                    "Trace A and Trace B both point to %s (%s %s, %d ms, %d spans). Select two distinct traces to compare latency or failures."
                            .formatted(a.traceId(), safeStr(a.httpMethod()), safeStr(a.endpoint()), a.totalDurationMs(), a.spanCount()),
                    List.of("No metric differences exist because the same trace was provided for both sides."),
                    List.of(new EvidenceItem("DURATION", a.traceId(), "wall-clock totalDurationMs",
                            "Measured duration is %d ms across %d span(s).".formatted(a.totalDurationMs(), a.spanCount()))),
                    limitations
            );
        }

        // 1. Wall-clock duration finding
        if (durationComp.deltaMs() > 0) {
            String pctText = durationComp.deltaPercentage() != null
                    ? " (+%s%%)".formatted(durationComp.deltaPercentage())
                    : "";
            findings.add("End-to-end wall-clock duration regressed by +%d ms%s from %d ms (Trace A) to %d ms (Trace B)."
                    .formatted(durationComp.deltaMs(), pctText, durationComp.traceAMs(), durationComp.traceBMs()));
        } else if (durationComp.deltaMs() < 0) {
            String pctText = durationComp.deltaPercentage() != null
                    ? " (%s%%)".formatted(durationComp.deltaPercentage())
                    : "";
            findings.add("End-to-end wall-clock duration improved by %d ms%s from %d ms (Trace A) to %d ms (Trace B)."
                    .formatted(durationComp.deltaMs(), pctText, durationComp.traceAMs(), durationComp.traceBMs()));
        } else {
            findings.add("End-to-end wall-clock duration remained unchanged at %d ms.".formatted(durationComp.traceBMs()));
        }

        evidence.add(new EvidenceItem(
                "DURATION",
                "%s -> %s".formatted(shortId(a.traceId()), shortId(b.traceId())),
                "wall-clock totalDurationMs",
                "Trace A = %d ms, Trace B = %d ms (delta %+d ms)".formatted(
                        a.totalDurationMs(), b.totalDurationMs(), durationComp.deltaMs())
        ));

        // 2. Consistent attribution metric across headline, findings, narrative, evidence & share%
        if (!regressionContributors.isEmpty()) {
            ServiceLatencyDiff top = regressionContributors.get(0);
            findings.add("Largest measured service slowdown came from '%s' using %s: +%d ms (%d ms -> %d ms, %s%% share of added %s)."
                    .formatted(
                            top.serviceName(),
                            attributionMetric,
                            top.attributedDeltaMs(),
                            top.attributedAMs(),
                            top.attributedBMs(),
                            top.attributionSharePct(),
                            attributionMetric
                    ));
            evidence.add(new EvidenceItem(
                    "SERVICE_ATTRIBUTION",
                    top.serviceName(),
                    attributionMetric,
                    "Changed from %d ms to %d ms (delta %+d ms, %s%% share; total span time %d ms -> %d ms)."
                            .formatted(
                                    top.attributedAMs(),
                                    top.attributedBMs(),
                                    top.attributedDeltaMs(),
                                    top.attributionSharePct(),
                                    top.totalSpanTimeAMs(),
                                    top.totalSpanTimeBMs()
                            )
            ));
        }

        serviceBreakdown.stream()
                .filter(s -> s.attributedDeltaMs() < 0)
                .min(Comparator.comparingLong(ServiceLatencyDiff::attributedDeltaMs))
                .ifPresent(gain -> findings.add("'%s' improved by %d ms in %s (%d ms -> %d ms)."
                        .formatted(
                                gain.serviceName(),
                                gain.attributedDeltaMs(),
                                attributionMetric,
                                gain.attributedAMs(),
                                gain.attributedBMs()
                        )));

        // 3. Operation-level total span time shift
        operationDiffs.stream()
                .filter(op -> op.deltaMs() != 0)
                .findFirst()
                .ifPresent(topOp -> {
                    String verb = topOp.deltaMs() > 0 ? "increased" : "decreased";
                    findings.add("Largest operation span shift occurred in %s [%s], whose total span time %s by %+d ms (%d ms -> %d ms)."
                            .formatted(topOp.serviceName(), topOp.operationName(), verb,
                                    topOp.deltaMs(), topOp.traceAMs(), topOp.traceBMs()));
                    evidence.add(new EvidenceItem(
                            "OPERATION",
                            topOp.serviceName(),
                            topOp.operationName() + " (total span time ms)",
                            "Duration changed %d ms -> %d ms (%+d ms).".formatted(
                                    topOp.traceAMs(), topOp.traceBMs(), topOp.deltaMs())
                    ));
                });

        // 4. Critical path duration & bottleneck shift
        if (cpComp.deltaMs() != 0 || cpComp.bottleneckShifted()) {
            StringBuilder cpMsg = new StringBuilder();
            cpMsg.append("Critical path duration changed from %d ms to %d ms (%+d ms)."
                    .formatted(cpComp.traceADurationMs(), cpComp.traceBDurationMs(), cpComp.deltaMs()));
            if (cpComp.bottleneckShifted() && cpComp.traceBBottleneckService() != null) {
                cpMsg.append(" Primary bottleneck shifted from %s (%s) to %s (%s)."
                        .formatted(
                                safeStr(cpComp.traceABottleneckService()),
                                safeStr(cpComp.traceABottleneckOperation()),
                                safeStr(cpComp.traceBBottleneckService()),
                                safeStr(cpComp.traceBBottleneckOperation())
                        ));
            }
            findings.add(cpMsg.toString());
            evidence.add(new EvidenceItem(
                    "CRITICAL_PATH",
                    shortId(b.traceId()),
                    "critical-path ms",
                    cpMsg.toString()
            ));
        }

        // 5. Span count diff
        if (spanCountComp.delta() != 0) {
            findings.add("Span count changed by %+d (%d spans in Trace A vs %d spans in Trace B)."
                    .formatted(spanCountComp.delta(), spanCountComp.traceACount(), spanCountComp.traceBCount()));
        }

        // 6. Failure & error message evidence
        if (failedSpanComp.delta() > 0 || !errorComp.newErrorMessages().isEmpty()) {
            findings.add("Failed spans increased from %d (Trace A) to %d (Trace B)%s."
                    .formatted(
                            errorComp.traceAErrorCount(),
                            errorComp.traceBErrorCount(),
                            errorComp.newErrorMessages().isEmpty()
                                    ? ""
                                    : ", introducing error: \"" + errorComp.newErrorMessages().get(0) + "\""
                    ));
            for (FailedSpanDetail failed : errorComp.traceBFailedSpans().stream().limit(3).toList()) {
                evidence.add(new EvidenceItem(
                        "ERROR_SPAN",
                        failed.serviceName(),
                        failed.operationName(),
                        failed.errorMessage() != null
                                ? "Failed with message: \"%s\" (%d ms).".formatted(failed.errorMessage(), failed.durationMs())
                                : "Span status = %s (%d ms); no span errorMessage recorded.".formatted(
                                        safeStr(failed.status()), failed.durationMs())
                ));
            }
        } else if (failedSpanComp.delta() < 0) {
            findings.add("Error reliability improved: failed spans dropped from %d in Trace A to %d in Trace B."
                    .formatted(errorComp.traceAErrorCount(), errorComp.traceBErrorCount()));
        }

        // 7. Strict evidence limitations (never speculate!)
        if (a.spanCount() == 0) {
            limitations.add("Trace A ('%s') has 0 persisted spans; service total span time and critical path comparisons for Trace A are limited."
                    .formatted(a.traceId()));
        }
        if (b.spanCount() == 0) {
            limitations.add("Trace B ('%s') has 0 persisted spans; service total span time and critical path comparisons for Trace B are limited."
                    .formatted(b.traceId()));
        }
        boolean bHttpErrorWithoutSpanMsg = ((b.statusCode() != null && b.statusCode() >= 400) || b.failedSpanCount() > 0)
                && b.errorMessages().isEmpty();
        if (bHttpErrorWithoutSpanMsg) {
            limitations.add("Trace B reported error status (HTTP %s / %d failed span(s)) without detailed span errorMessage strings; root cause beyond observed timing and status cannot be inferred."
                    .formatted(b.statusCode() != null ? b.statusCode() : "N/A", b.failedSpanCount()));
        }
        for (String w : a.warnings()) {
            limitations.add("Trace A: " + w);
        }
        for (String w : b.warnings()) {
            limitations.add("Trace B: " + w);
        }

        String overallVerdict = resolveOverallVerdict(durationComp, failedSpanComp);
        String confidence = (a.spanCount() > 0 && b.spanCount() > 0 && limitations.isEmpty())
                ? "HIGH"
                : (a.spanCount() > 0 && b.spanCount() > 0 ? "MODERATE" : "LIMITED");

        String headline = buildHeadline(overallVerdict, attributionMetric, durationComp, failedSpanComp, regressionContributors);
        String narrative = buildNarrative(a, b, overallVerdict, attributionMetric, durationComp, regressionContributors, errorComp, cpComp);

        return new ComparisonInsight(
                overallVerdict,
                confidence,
                headline,
                narrative,
                findings,
                evidence,
                limitations.stream().distinct().toList()
        );
    }

    private String resolveOverallVerdict(DurationComparison durationComp, CountComparison failedSpanComp) {
        boolean latencyRegressed = durationComp.deltaMs() > 0;
        boolean latencyImproved = durationComp.deltaMs() < 0;
        boolean errorsRegressed = failedSpanComp.delta() > 0;
        boolean errorsImproved = failedSpanComp.delta() < 0;

        if ((latencyRegressed && errorsImproved) || (latencyImproved && errorsRegressed)) {
            return "MIXED";
        }
        if (latencyRegressed || errorsRegressed) {
            return VERDICT_REGRESSION;
        }
        if (latencyImproved || errorsImproved) {
            return VERDICT_IMPROVEMENT;
        }
        return VERDICT_UNCHANGED;
    }

    private String buildHeadline(
            String overallVerdict,
            String attributionMetric,
            DurationComparison durationComp,
            CountComparison failedSpanComp,
            List<ServiceLatencyDiff> regressionContributors
    ) {
        return switch (overallVerdict) {
            case VERDICT_REGRESSION -> {
                if (!regressionContributors.isEmpty() && durationComp.deltaMs() > 0) {
                    ServiceLatencyDiff top = regressionContributors.get(0);
                    yield "Wall-clock regression (+%d ms): top contributor is %s (+%d %s)"
                            .formatted(durationComp.deltaMs(), top.serviceName(), top.attributedDeltaMs(), attributionMetric);
                }
                if (failedSpanComp.delta() > 0) {
                    yield "Error regression (+%d failed span(s)) observed in Trace B".formatted(failedSpanComp.delta());
                }
                yield "Duration regression (+%d ms) observed in Trace B".formatted(durationComp.deltaMs());
            }
            case VERDICT_IMPROVEMENT -> durationComp.deltaMs() < 0
                    ? "Trace B completed %d ms faster than Trace A".formatted(Math.abs(durationComp.deltaMs()))
                    : "Trace B reduced failed spans by %d compared to Trace A".formatted(Math.abs(failedSpanComp.delta()));
            case "MIXED" -> "Mixed result: duration and error outcomes moved in opposite directions";
            default -> "No measurable duration or failure difference between Trace A and Trace B";
        };
    }

    private String buildNarrative(
            TraceSnapshotSummary a,
            TraceSnapshotSummary b,
            String overallVerdict,
            String attributionMetric,
            DurationComparison durationComp,
            List<ServiceLatencyDiff> regressionContributors,
            ErrorComparison errorComp,
            CriticalPathComparison cpComp
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("Comparing baseline Trace A (%s, %d ms, %d spans) with target Trace B (%s, %d ms, %d spans): "
                .formatted(shortId(a.traceId()), a.totalDurationMs(), a.spanCount(),
                        shortId(b.traceId()), b.totalDurationMs(), b.spanCount()));

        if (durationComp.deltaMs() > 0) {
            sb.append("Trace B took %d ms longer end-to-end".formatted(durationComp.deltaMs()));
            if (durationComp.deltaPercentage() != null) {
                sb.append(" (+%s%%)".formatted(durationComp.deltaPercentage()));
            }
            sb.append(". ");
        } else if (durationComp.deltaMs() < 0) {
            sb.append("Trace B finished %d ms faster end-to-end".formatted(Math.abs(durationComp.deltaMs())));
            if (durationComp.deltaPercentage() != null) {
                sb.append(" (%s%%)".formatted(durationComp.deltaPercentage()));
            }
            sb.append(". ");
        } else {
            sb.append("wall-clock duration remained identical at %d ms. ".formatted(b.totalDurationMs()));
        }

        if (!regressionContributors.isEmpty()) {
            ServiceLatencyDiff top = regressionContributors.get(0);
            sb.append("Using %s for attribution, '%s' increased by +%d ms (%s%% share of added %s). "
                    .formatted(attributionMetric, top.serviceName(), top.attributedDeltaMs(),
                            top.attributionSharePct(), attributionMetric));
        }

        if (cpComp.bottleneckShifted() && cpComp.traceBBottleneckService() != null) {
            sb.append("The critical path bottleneck shifted to %s (%s). "
                    .formatted(cpComp.traceBBottleneckService(), safeStr(cpComp.traceBBottleneckOperation())));
        }

        if (!errorComp.newErrorMessages().isEmpty()) {
            sb.append("Observed new error message(s) in Trace B: %s."
                    .formatted(String.join("; ", errorComp.newErrorMessages())));
        } else if ("MIXED".equals(overallVerdict) || errorComp.traceBErrorCount() > errorComp.traceAErrorCount()) {
            sb.append("Failed span count rose from %d to %d."
                    .formatted(errorComp.traceAErrorCount(), errorComp.traceBErrorCount()));
        } else if (errorComp.traceBErrorCount() < errorComp.traceAErrorCount()) {
            sb.append("Failed span count dropped from %d to %d."
                    .formatted(errorComp.traceAErrorCount(), errorComp.traceBErrorCount()));
        }

        return sb.toString().trim();
    }

    private static Map<String, List<SpanEntity>> groupSpansByService(List<SpanEntity> spans) {
        return spans.stream().collect(Collectors.groupingBy(
                span -> firstNonBlank(span.getServiceName(), "unknown-service"),
                LinkedHashMap::new,
                Collectors.toList()
        ));
    }

    private static Map<String, AggregatedOpMetrics> aggregateOperations(List<SpanEntity> spans) {
        Map<String, List<SpanEntity>> grouped = spans.stream().collect(Collectors.groupingBy(
                span -> firstNonBlank(span.getServiceName(), "unknown-service")
                        + "::" + firstNonBlank(span.getOperationName(), "unknown-op"),
                LinkedHashMap::new,
                Collectors.toList()
        ));

        Map<String, AggregatedOpMetrics> result = new LinkedHashMap<>();
        grouped.forEach((key, list) -> {
            SpanEntity sample = list.get(0);
            long totalMs = list.stream().mapToLong(s -> safeDuration(s.getDurationMs())).sum();
            long failed = list.stream().filter(TraceComparisonService::isFailedSpan).count();
            result.put(key, new AggregatedOpMetrics(
                    firstNonBlank(sample.getServiceName(), "unknown-service"),
                    firstNonBlank(sample.getOperationName(), "unknown-op"),
                    totalMs,
                    list.size(),
                    failed
            ));
        });
        return result;
    }

    private static List<String> formatCriticalChain(List<CriticalSpanDto> spans) {
        return spans.stream()
                .map(s -> "%s: %s (%d critical-path ms)".formatted(s.serviceName(), s.operationName(), s.criticalContributionMs()))
                .toList();
    }

    private static boolean isFailedSpan(SpanEntity span) {
        return "ERROR".equalsIgnoreCase(span.getStatus())
                || (span.getErrorMessage() != null && !span.getErrorMessage().isBlank());
    }

    private static long safeDuration(Long value) {
        return value != null && value >= 0 ? value : 0L;
    }

    private static String cleanText(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) return primary.trim();
        if (fallback != null && !fallback.isBlank()) return fallback.trim();
        return null;
    }

    private static String safeStr(String value) {
        return value == null || value.isBlank() ? "N/A" : value;
    }

    private static String shortId(String id) {
        return id != null && id.length() > 12 ? id.substring(0, 12) + "…" : safeStr(id);
    }

    private static double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
