package com.tracenest.analysis.model;

import java.util.Collections;
import java.util.Map;

/**
 * TraceErrorMetrics – Error evaluation result for a single trace and its spans.
 */
public record TraceErrorMetrics(
        boolean failedRequest,
        Integer httpStatusCode,
        long errorSpanCount,
        double errorPercentage,
        Map<String, Long> errorsByService
) {
    public TraceErrorMetrics {
        errorsByService = errorsByService != null
                ? Collections.unmodifiableMap(errorsByService)
                : Collections.emptyMap();
    }
}
