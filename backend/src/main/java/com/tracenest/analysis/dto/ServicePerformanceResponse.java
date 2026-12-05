package com.tracenest.analysis.dto;

/**
 * ServicePerformanceResponse – Aggregated latency, request volume, and error rate
 * statistics for a registered microservice.
 */
public record ServicePerformanceResponse(
        String serviceName,
        String serviceStatus,
        long totalRequests,
        double averageResponseTimeMs,
        long minResponseTimeMs,
        long maxResponseTimeMs,
        long errorCount,
        double errorPercentage
) {}
