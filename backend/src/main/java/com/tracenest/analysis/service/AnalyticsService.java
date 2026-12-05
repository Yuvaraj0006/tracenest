package com.tracenest.analysis.service;

import com.tracenest.alert.model.AlertStatus;
import com.tracenest.analysis.dto.AnalyticsSummaryResponse;
import com.tracenest.analysis.dto.LatencyAnalyticsResponse;
import com.tracenest.analysis.model.GlobalTraceErrorAggregate;
import com.tracenest.analysis.model.ServiceTraceAggregate;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * AnalyticsService – Aggregates summary and latency metrics across existing repositories
 * for `GET /api/v1/analytics/summary` and `GET /api/v1/analytics/latency`.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnalyticsService {

    private final TraceRepository traceRepository;
    private final ServiceRepository serviceRepository;
    private final AnomalyRepository anomalyRepository;
    private final AlertRepository alertRepository;

    public AnalyticsSummaryResponse getSummary() {
        GlobalTraceErrorAggregate global = traceRepository.getGlobalTraceErrorSummary();
        long totalRequests = global != null && global.totalTraces() != null ? global.totalTraces() : 0L;
        long failedRequests = global != null && global.failedTraces() != null ? global.failedTraces() : 0L;
        long successfulRequests = Math.max(0L, totalRequests - failedRequests);
        double errorRate = totalRequests > 0 ? round2((failedRequests * 100.0) / totalRequests) : 0.0;
        double avgLatencyMs = totalRequests > 0 ? round2(traceRepository.getGlobalAverageDurationMs()) : 0.0;

        long activeAnomalies = anomalyRepository.count();
        long activeAlerts = alertRepository.countByStatus(AlertStatus.ACTIVE);
        long acknowledgedAlerts = alertRepository.countByStatus(AlertStatus.ACKNOWLEDGED);
        long openAlerts = activeAlerts + acknowledgedAlerts;

        List<ServiceEntity> services = serviceRepository.findAll();
        long up = 0;
        long degraded = 0;
        long down = 0;
        long unknown = 0;
        for (ServiceEntity svc : services) {
            ServiceHealthStatus health = svc.getHealthStatus() != null
                    ? svc.getHealthStatus()
                    : ServiceHealthStatus.UNKNOWN;
            switch (health) {
                case UP -> up++;
                case DEGRADED -> degraded++;
                case DOWN -> down++;
                case UNKNOWN -> unknown++;
            }
        }
        AnalyticsSummaryResponse.ServiceHealthBreakdown healthBreakdown =
                new AnalyticsSummaryResponse.ServiceHealthBreakdown(
                        services.size(), up, degraded, down, unknown
                );

        List<AnalyticsSummaryResponse.SlowestServiceEntry> slowestServices =
                computeSlowestServices().stream().limit(5).toList();

        return new AnalyticsSummaryResponse(
                totalRequests,
                successfulRequests,
                failedRequests,
                errorRate,
                avgLatencyMs,
                activeAnomalies,
                openAlerts,
                activeAlerts,
                healthBreakdown,
                slowestServices
        );
    }

    public LatencyAnalyticsResponse getLatency() {
        GlobalTraceErrorAggregate global = traceRepository.getGlobalTraceErrorSummary();
        long totalRequests = global != null && global.totalTraces() != null ? global.totalTraces() : 0L;
        double avgLatencyMs = totalRequests > 0 ? round2(traceRepository.getGlobalAverageDurationMs()) : 0.0;

        List<AnalyticsSummaryResponse.SlowestServiceEntry> byLatency = computeSlowestServices();
        long maxObservedMs = byLatency.stream()
                .mapToLong(AnalyticsSummaryResponse.SlowestServiceEntry::maxResponseTimeMs)
                .max()
                .orElse(0L);

        List<TraceEntity> recentDesc = traceRepository.findTop25ByOrderByTimestampDesc();
        List<TraceEntity> chronological = new java.util.ArrayList<>(recentDesc);
        Collections.reverse(chronological);

        List<LatencyAnalyticsResponse.LatencyPoint> series = chronological.stream()
                .map(t -> new LatencyAnalyticsResponse.LatencyPoint(
                        t.getTraceId(),
                        t.getServiceName(),
                        t.getEndpoint(),
                        t.getStatusCode(),
                        t.getDurationMs(),
                        t.getTimestamp()
                ))
                .toList();

        return new LatencyAnalyticsResponse(avgLatencyMs, maxObservedMs, byLatency, series);
    }

    private List<AnalyticsSummaryResponse.SlowestServiceEntry> computeSlowestServices() {
        List<ServiceTraceAggregate> stats = traceRepository.aggregateAllServiceTraceStats();
        return stats.stream()
                .map(agg -> {
                    long count = agg.totalRequests() != null ? agg.totalRequests() : 0L;
                    long errors = agg.errorCount() != null ? agg.errorCount() : 0L;
                    double avg = agg.averageResponseTimeMs() != null ? round2(agg.averageResponseTimeMs()) : 0.0;
                    long min = agg.minResponseTimeMs() != null ? agg.minResponseTimeMs() : 0L;
                    long max = agg.maxResponseTimeMs() != null ? agg.maxResponseTimeMs() : 0L;
                    double errPct = count > 0 ? round2((errors * 100.0) / count) : 0.0;
                    return new AnalyticsSummaryResponse.SlowestServiceEntry(
                            agg.serviceName(), count, avg, min, max, errors, errPct
                    );
                })
                .sorted(Comparator.comparingDouble(
                        AnalyticsSummaryResponse.SlowestServiceEntry::averageResponseTimeMs
                ).reversed())
                .toList();
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
