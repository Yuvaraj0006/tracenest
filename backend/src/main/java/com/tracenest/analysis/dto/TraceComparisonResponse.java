package com.tracenest.analysis.dto;

import com.tracenest.criticalpath.dto.CriticalSpanDto;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * TraceComparisonResponse – Side-by-side comparison and evidence-based rule-based
 * diagnosis explaining duration, span, service, critical-path, and failure differences
 * between two distributed traces (Trace A baseline vs. Trace B target).
 */
public record TraceComparisonResponse(
        String traceIdA,
        String traceIdB,
        String attributionMetric,
        String parallelSpanNote,
        TraceSnapshotSummary traceA,
        TraceSnapshotSummary traceB,
        DurationComparison durationComparison,
        CountComparison spanCountComparison,
        CountComparison failedSpanComparison,
        CriticalPathComparison criticalPathComparison,
        List<ServiceLatencyDiff> serviceBreakdown,
        List<ServiceLatencyDiff> latencyRegressionContributors,
        List<OperationDiff> operationDiffs,
        ErrorComparison errorComparison,
        ComparisonInsight insights
) {
    public TraceComparisonResponse {
        serviceBreakdown = immutableList(serviceBreakdown);
        latencyRegressionContributors = immutableList(latencyRegressionContributors);
        operationDiffs = immutableList(operationDiffs);
    }

    public record TraceSnapshotSummary(
            String traceId,
            String serviceName,
            String endpoint,
            String httpMethod,
            Integer statusCode,
            String environment,
            Instant timestamp,
            long totalDurationMs,
            long criticalPathDurationMs,
            double criticalPathRatioPct,
            int spanCount,
            long failedSpanCount,
            String slowestService,
            String criticalSlowestOperation,
            long criticalBottleneckMs,
            boolean demo,
            boolean traceComplete,
            Map<String, Long> serviceTotalSpanTimeMs,
            List<CriticalSpanDto> criticalPathSpans,
            List<FailedSpanDetail> failedSpans,
            List<String> errorMessages,
            List<String> warnings
    ) {
        public TraceSnapshotSummary {
            serviceTotalSpanTimeMs = serviceTotalSpanTimeMs != null
                    ? Collections.unmodifiableMap(serviceTotalSpanTimeMs)
                    : Collections.emptyMap();
            criticalPathSpans = immutableList(criticalPathSpans);
            failedSpans = immutableList(failedSpans);
            errorMessages = immutableList(errorMessages);
            warnings = immutableList(warnings);
        }
    }

    public record DurationComparison(
            long traceAMs,
            long traceBMs,
            long deltaMs,
            Double deltaPercentage,
            String verdict
    ) {}

    public record CountComparison(
            long traceACount,
            long traceBCount,
            long delta,
            String verdict
    ) {}

    public record CriticalPathComparison(
            long traceADurationMs,
            long traceBDurationMs,
            long deltaMs,
            Double deltaPercentage,
            String verdict,
            String traceABottleneckService,
            String traceBBottleneckService,
            String traceABottleneckOperation,
            String traceBBottleneckOperation,
            boolean bottleneckShifted,
            List<String> traceACriticalChain,
            List<String> traceBCriticalChain
    ) {
        public CriticalPathComparison {
            traceACriticalChain = immutableList(traceACriticalChain);
            traceBCriticalChain = immutableList(traceBCriticalChain);
        }
    }

    public record ServiceLatencyDiff(
            String serviceName,
            long totalSpanTimeAMs,
            long totalSpanTimeBMs,
            long totalSpanTimeDeltaMs,
            Double totalSpanTimeDeltaPct,
            long criticalPathAMs,
            long criticalPathBMs,
            long criticalPathDeltaMs,
            String attributionMetric,
            long attributedAMs,
            long attributedBMs,
            long attributedDeltaMs,
            double attributionSharePct,
            int traceASpanCount,
            int traceBSpanCount,
            long traceAFailedCount,
            long traceBFailedCount,
            String verdict
    ) {}

    public record OperationDiff(
            String serviceName,
            String operationName,
            long traceAMs,
            long traceBMs,
            long deltaMs,
            Double deltaPercentage,
            int traceACount,
            int traceBCount,
            long traceAFailedCount,
            long traceBFailedCount,
            String verdict
    ) {}

    public record FailedSpanDetail(
            String spanId,
            String serviceName,
            String operationName,
            long durationMs,
            String status,
            String errorMessage
    ) {}

    public record ErrorComparison(
            long traceAErrorCount,
            long traceBErrorCount,
            List<String> newErrorMessages,
            List<String> resolvedErrorMessages,
            List<String> commonErrorMessages,
            List<FailedSpanDetail> traceAFailedSpans,
            List<FailedSpanDetail> traceBFailedSpans
    ) {
        public ErrorComparison {
            newErrorMessages = immutableList(newErrorMessages);
            resolvedErrorMessages = immutableList(resolvedErrorMessages);
            commonErrorMessages = immutableList(commonErrorMessages);
            traceAFailedSpans = immutableList(traceAFailedSpans);
            traceBFailedSpans = immutableList(traceBFailedSpans);
        }
    }

    public record EvidenceItem(
            String category,
            String traceReference,
            String metric,
            String observation
    ) {}

    public record ComparisonInsight(
            String verdict,
            String confidence,
            String headline,
            String summaryNarrative,
            List<String> keyFindings,
            List<EvidenceItem> evidenceItems,
            List<String> limitations
    ) {
        public ComparisonInsight {
            keyFindings = immutableList(keyFindings);
            evidenceItems = immutableList(evidenceItems);
            limitations = immutableList(limitations);
        }
    }

    private static <T> List<T> immutableList(List<T> items) {
        return items != null ? Collections.unmodifiableList(items) : Collections.emptyList();
    }
}
