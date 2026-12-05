package com.tracenest.anomaly.detector;

import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;

import java.time.Instant;
import java.util.*;

/**
 * AnomalyDetectionContext – Shared immutable snapshot of baseline and evaluation telemetry
 * passed to all detectors in a single detection cycle to eliminate duplicate database queries.
 */
public record AnomalyDetectionContext(
        Instant baselineStart,
        Instant evaluationStart,
        Instant referenceTime,
        Map<String, List<TraceEntity>> baselineTracesByService,
        Map<String, List<TraceEntity>> evaluationTracesByService,
        Map<ServiceOperationKey, List<SpanEntity>> baselineSpansByOperation,
        Map<ServiceOperationKey, List<SpanEntity>> evaluationSpansByOperation
) {
    public record ServiceOperationKey(String serviceName, String operationName) {}

    public Set<String> allObservedServices() {
        Set<String> services = new LinkedHashSet<>();
        if (baselineTracesByService != null) {
            services.addAll(baselineTracesByService.keySet());
        }
        if (evaluationTracesByService != null) {
            services.addAll(evaluationTracesByService.keySet());
        }
        return services;
    }
}
