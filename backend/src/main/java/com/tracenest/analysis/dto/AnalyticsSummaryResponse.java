package com.tracenest.analysis.dto;

import java.util.List;

/**
 * Aggregated platform analytics summary (`GET /api/v1/analytics/summary`).
 */
public record AnalyticsSummaryResponse(
        long totalRequests,
        long successfulRequests,
        long failedRequests,
        double errorRatePercentage,
        double averageResponseTimeMs,
        long activeAnomalies,
        long openAlerts,
        long activeAlerts,
        ServiceHealthBreakdown serviceHealth,
        List<SlowestServiceEntry> slowestServices
) {
    public record ServiceHealthBreakdown(
            long total,
            long up,
            long degraded,
            long down,
            long unknown
    ) {}

    public record SlowestServiceEntry(
            String serviceName,
            long requestCount,
            double averageResponseTimeMs,
            long minResponseTimeMs,
            long maxResponseTimeMs,
            long failedRequests,
            double errorRatePercentage
    ) {}
}
