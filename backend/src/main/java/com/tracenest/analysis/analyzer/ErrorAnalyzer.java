package com.tracenest.analysis.analyzer;

import com.tracenest.analysis.model.TraceErrorMetrics;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * ErrorAnalyzer – Identifies HTTP failures, error spans, per-service error counts,
 * and calculates safe error percentages without division-by-zero risks.
 */
@Component
public class ErrorAnalyzer {

    public static final int HTTP_ERROR_STATUS_THRESHOLD = 400;

    /**
     * Evaluate error metrics for a single trace and its spans.
     */
    public TraceErrorMetrics analyzeTraceErrors(TraceEntity trace, List<SpanEntity> spans) {
        Integer statusCode = trace != null ? trace.getStatusCode() : null;
        boolean failedRequest = isFailedHttpStatus(statusCode);

        if (spans == null || spans.isEmpty()) {
            return new TraceErrorMetrics(
                    failedRequest,
                    statusCode,
                    0L,
                    0.0,
                    Collections.emptyMap()
            );
        }

        List<SpanEntity> errorSpans = spans.stream()
                .filter(span -> isErrorSpan(span, trace))
                .toList();

        long errorSpanCount = errorSpans.size();
        double errorPercentage = calculatePercentage(errorSpanCount, spans.size());

        Map<String, Long> errorsByService = errorSpans.stream()
                .filter(span -> span.getServiceName() != null)
                .collect(Collectors.groupingBy(
                        SpanEntity::getServiceName,
                        LinkedHashMap::new,
                        Collectors.counting()
                ));

        return new TraceErrorMetrics(
                failedRequest,
                statusCode,
                errorSpanCount,
                errorPercentage,
                errorsByService
        );
    }

    /**
     * Determine whether an HTTP status code indicates a client or server error (>= 400).
     */
    public boolean isFailedHttpStatus(Integer statusCode) {
        return statusCode != null && statusCode >= HTTP_ERROR_STATUS_THRESHOLD;
    }

    /**
     * Determine whether a span has an error status.
     * Supports both explicitly persisted span status ('ERROR') and legacy root spans
     * associated with failed HTTP traces.
     */
    public boolean isErrorSpan(SpanEntity span, TraceEntity traceContext) {
        if (span == null) {
            return false;
        }
        if (span.getStatus() != null && !span.getStatus().isBlank()) {
            return "ERROR".equalsIgnoreCase(span.getStatus().trim());
        }
        TraceEntity effectiveTrace = traceContext != null ? traceContext : span.getTrace();
        boolean isRoot = span.getParentSpanId() == null || span.getParentSpanId().isBlank();
        return isRoot && effectiveTrace != null && isFailedHttpStatus(effectiveTrace.getStatusCode());
    }

    /**
     * Calculate percentage safely, returning 0.0 when the denominator is zero or negative.
     */
    public double calculatePercentage(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return ExecutionTimeAnalyzer.roundToTwoDecimals((numerator * 100.0) / denominator);
    }
}
