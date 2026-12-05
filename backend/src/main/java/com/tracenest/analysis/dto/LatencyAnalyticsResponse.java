package com.tracenest.analysis.dto;

import java.time.Instant;
import java.util.List;

/**
 * Platform latency analytics breakdown (`GET /api/v1/analytics/latency`).
 */
public record LatencyAnalyticsResponse(
        double averageResponseTimeMs,
        long maxObservedMs,
        List<AnalyticsSummaryResponse.SlowestServiceEntry> servicesByLatency,
        List<LatencyPoint> recentSeries
) {
    public record LatencyPoint(
            String traceId,
            String serviceName,
            String endpoint,
            Integer statusCode,
            Long durationMs,
            Instant timestamp
    ) {}
}
