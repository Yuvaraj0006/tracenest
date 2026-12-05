package com.tracenest.analysis.service;

import com.tracenest.analysis.analyzer.ErrorAnalyzer;
import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.analysis.analyzer.TraceHierarchyAnalyzer;
import com.tracenest.analysis.dto.ErrorAnalysisResponse;
import com.tracenest.analysis.dto.ErrorAnalysisResponse.FailedTraceSummary;
import com.tracenest.analysis.dto.ErrorAnalysisResponse.ServiceErrorSummary;
import com.tracenest.analysis.dto.ServicePerformanceResponse;
import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.model.*;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * TraceAnalysisService – Orchestrates performance, error, and structural hierarchy
 * analysis over persisted distributed traces and spans.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TraceAnalysisService {

    private static final int DEFAULT_RECENT_ERROR_LIMIT = 10;
    private static final int MAX_RECENT_ERROR_LIMIT = 50;

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final ServiceRepository serviceRepository;
    private final ExecutionTimeAnalyzer executionTimeAnalyzer;
    private final ErrorAnalyzer errorAnalyzer;
    private final TraceHierarchyAnalyzer traceHierarchyAnalyzer;

    /**
     * Perform detailed execution time, error, and hierarchy analysis for a single trace.
     *
     * @param traceId distributed trace identifier
     * @return comprehensive trace analysis response
     */
    public TraceAnalysisResponse analyzeTrace(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            throw new IllegalArgumentException("Trace ID must not be blank");
        }

        String normalizedTraceId = traceId.trim();
        TraceEntity trace = traceRepository.findByTraceId(normalizedTraceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Trace with ID '%s' not found".formatted(normalizedTraceId)
                ));

        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(normalizedTraceId);
        return analyzeTrace(trace, spans);
    }

    /**
     * Perform detailed execution time, error, and hierarchy analysis using pre-loaded
     * {@link TraceEntity} and {@link SpanEntity} records so callers avoid redundant queries.
     */
    public TraceAnalysisResponse analyzeTrace(TraceEntity trace, List<SpanEntity> spans) {
        if (trace == null) {
            throw new IllegalArgumentException("Trace must not be null");
        }
        List<SpanEntity> safeSpans = spans != null ? spans : List.of();
        String normalizedTraceId = trace.getTraceId();

        ExecutionTimeMetrics timing = executionTimeAnalyzer.analyze(trace, safeSpans);
        TraceErrorMetrics errorMetrics = errorAnalyzer.analyzeTraceErrors(trace, safeSpans);
        TraceHierarchyResult hierarchy = traceHierarchyAnalyzer.analyzeHierarchy(
                normalizedTraceId, safeSpans, trace, timing, errorAnalyzer
        );

        Set<String> orphanIds = new HashSet<>(hierarchy.orphanedSpanIds());

        List<SpanAnalysisResponse> analyzedSpans = safeSpans.stream()
                .map(span -> toSpanAnalysisResponse(span, trace, timing, orphanIds))
                .toList();

        SpanAnalysisResponse slowestSpan = timing.slowestSpan() != null
                ? toSpanAnalysisResponse(timing.slowestSpan(), trace, timing, orphanIds)
                : null;

        return new TraceAnalysisResponse(
                trace.getTraceId(),
                trace.getServiceName(),
                trace.getEndpoint(),
                trace.getHttpMethod(),
                trace.getStatusCode(),
                errorMetrics.failedRequest(),
                trace.getTimestamp(),
                timing.totalTraceDurationMs(),
                safeSpans.size(),
                timing.averageSpanDurationMs(),
                timing.minSpanDurationMs(),
                timing.maxSpanDurationMs(),
                slowestSpan,
                timing.slowestService(),
                timing.serviceExecutionTimeMs(),
                errorMetrics.errorSpanCount(),
                errorMetrics.errorPercentage(),
                errorMetrics.errorsByService(),
                hierarchy.traceComplete(),
                hierarchy.maxDepth(),
                hierarchy.missingParentSpanIds(),
                hierarchy.orphanedSpanIds(),
                hierarchy.relationshipIssues(),
                analyzedSpans,
                hierarchy.hierarchy()
        );
    }

    /**
     * Compute latency and error statistics for all registered services using
     * database-side aggregation without loading historical trace records into memory.
     *
     * @return list of performance statistics sorted by service name
     */
    public List<ServicePerformanceResponse> analyzeServicesPerformance() {
        List<ServiceEntity> registeredServices = serviceRepository.findAll(
                Sort.by(Sort.Direction.ASC, "serviceName")
        );

        if (registeredServices.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> serviceNames = registeredServices.stream()
                .map(ServiceEntity::getServiceName)
                .toList();

        Map<String, ServiceTraceAggregate> statsByService = traceRepository
                .aggregateServicePerformance(serviceNames)
                .stream()
                .collect(Collectors.toMap(
                        ServiceTraceAggregate::serviceName,
                        Function.identity(),
                        (first, second) -> first
                ));

        return registeredServices.stream()
                .map(service -> buildServicePerformanceResponse(service, statsByService.get(service.getServiceName())))
                .toList();
    }

    /**
     * Retrieve paginated slowest spans using database-level sorting and pagination.
     *
     * @param pageable      pagination and sorting specification
     * @param minDurationMs optional minimum span duration threshold in milliseconds
     * @return paginated analyzed spans
     */
    public Page<SpanAnalysisResponse> getSlowestSpans(Pageable pageable, Long minDurationMs) {
        if (minDurationMs != null && minDurationMs < 0) {
            throw new IllegalArgumentException("minDurationMs must be greater than or equal to 0");
        }

        Page<SpanEntity> spanPage = minDurationMs != null
                ? spanRepository.findByDurationMsGreaterThanEqual(minDurationMs, pageable)
                : spanRepository.findAllBy(pageable);

        return spanPage.map(span -> SpanAnalysisResponse.fromEntity(
                span,
                errorAnalyzer.isErrorSpan(span, span.getTrace())
        ));
    }

    /**
     * Compute system-wide and per-service error statistics using database aggregations
     * plus bounded recent failure samples.
     *
     * @return error statistics response
     */
    public ErrorAnalysisResponse analyzeErrors() {
        return analyzeErrors(DEFAULT_RECENT_ERROR_LIMIT);
    }

    /**
     * Compute system-wide and per-service error statistics with configurable sample limit.
     *
     * @param recentLimit maximum number of recent failed traces / error spans to include (1..50)
     * @return error statistics response
     */
    public ErrorAnalysisResponse analyzeErrors(int recentLimit) {
        int boundedLimit = Math.min(Math.max(1, recentLimit), MAX_RECENT_ERROR_LIMIT);

        GlobalTraceErrorAggregate traceSummary = Optional.ofNullable(traceRepository.getGlobalTraceErrorSummary())
                .orElse(new GlobalTraceErrorAggregate(0L, 0L));
        GlobalSpanErrorAggregate spanSummary = Optional.ofNullable(spanRepository.getGlobalSpanErrorSummary())
                .orElse(new GlobalSpanErrorAggregate(0L, 0L));

        Map<String, ServiceTraceAggregate> traceStatsByService = traceRepository.aggregateAllServiceTraceStats()
                .stream()
                .collect(Collectors.toMap(
                        ServiceTraceAggregate::serviceName,
                        Function.identity(),
                        (first, second) -> first,
                        LinkedHashMap::new
                ));

        Map<String, ServiceSpanAggregate> spanStatsByService = spanRepository.aggregateSpanErrorsByService()
                .stream()
                .collect(Collectors.toMap(
                        ServiceSpanAggregate::serviceName,
                        Function.identity(),
                        (first, second) -> first,
                        LinkedHashMap::new
                ));

        Set<String> allServices = new LinkedHashSet<>();
        allServices.addAll(traceStatsByService.keySet());
        allServices.addAll(spanStatsByService.keySet());

        List<ServiceErrorSummary> serviceErrors = allServices.stream()
                .map(serviceName -> buildServiceErrorSummary(
                        serviceName,
                        traceStatsByService.get(serviceName),
                        spanStatsByService.get(serviceName)
                ))
                .sorted(Comparator.comparingLong(ServiceErrorSummary::failedRequests).reversed()
                        .thenComparing(Comparator.comparingLong(ServiceErrorSummary::errorSpans).reversed())
                        .thenComparing(ServiceErrorSummary::serviceName))
                .toList();

        List<FailedTraceSummary> recentFailedTraces = traceRepository
                .findByStatusCodeGreaterThanEqual(
                        ErrorAnalyzer.HTTP_ERROR_STATUS_THRESHOLD,
                        PageRequest.of(0, boundedLimit, Sort.by(Sort.Direction.DESC, "timestamp"))
                )
                .getContent()
                .stream()
                .map(FailedTraceSummary::fromEntity)
                .toList();

        List<SpanAnalysisResponse> recentErrorSpans = spanRepository
                .findErrorSpans(PageRequest.of(0, boundedLimit, Sort.by(Sort.Direction.DESC, "startTime")))
                .getContent()
                .stream()
                .map(span -> SpanAnalysisResponse.fromEntity(span, true))
                .toList();

        return new ErrorAnalysisResponse(
                traceSummary.totalTraces(),
                traceSummary.failedTraces(),
                errorAnalyzer.calculatePercentage(traceSummary.failedTraces(), traceSummary.totalTraces()),
                spanSummary.totalSpans(),
                spanSummary.errorSpans(),
                errorAnalyzer.calculatePercentage(spanSummary.errorSpans(), spanSummary.totalSpans()),
                serviceErrors,
                recentFailedTraces,
                recentErrorSpans
        );
    }

    private SpanAnalysisResponse toSpanAnalysisResponse(
            SpanEntity span,
            TraceEntity trace,
            ExecutionTimeMetrics timing,
            Set<String> orphanIds
    ) {
        boolean isError = errorAnalyzer.isErrorSpan(span, trace);
        double percentage = span.getSpanId() != null
                ? timing.spanPercentageBySpanId().getOrDefault(span.getSpanId(), 0.0)
                : 0.0;
        boolean isOrphan = span.getSpanId() != null && orphanIds.contains(span.getSpanId());
        return SpanAnalysisResponse.fromEntity(span, isError, percentage, isOrphan);
    }

    private ServicePerformanceResponse buildServicePerformanceResponse(
            ServiceEntity service,
            ServiceTraceAggregate stats
    ) {
        if (stats == null || stats.totalRequests() <= 0) {
            return new ServicePerformanceResponse(
                    service.getServiceName(),
                    service.getServiceStatus(),
                    0L,
                    0.0,
                    0L,
                    0L,
                    0L,
                    0.0
            );
        }

        double avgMs = ExecutionTimeAnalyzer.roundToTwoDecimals(stats.averageResponseTimeMs());
        double errorPct = errorAnalyzer.calculatePercentage(stats.errorCount(), stats.totalRequests());

        return new ServicePerformanceResponse(
                service.getServiceName(),
                service.getServiceStatus(),
                stats.totalRequests(),
                avgMs,
                stats.minResponseTimeMs(),
                stats.maxResponseTimeMs(),
                stats.errorCount(),
                errorPct
        );
    }

    private ServiceErrorSummary buildServiceErrorSummary(
            String serviceName,
            ServiceTraceAggregate traceStats,
            ServiceSpanAggregate spanStats
    ) {
        long totalRequests = traceStats != null ? traceStats.totalRequests() : 0L;
        long failedRequests = traceStats != null ? traceStats.errorCount() : 0L;
        long totalSpans = spanStats != null ? spanStats.totalSpans() : 0L;
        long errorSpans = spanStats != null ? spanStats.errorSpans() : 0L;

        return new ServiceErrorSummary(
                serviceName,
                totalRequests,
                failedRequests,
                errorAnalyzer.calculatePercentage(failedRequests, totalRequests),
                totalSpans,
                errorSpans,
                errorAnalyzer.calculatePercentage(errorSpans, totalSpans)
        );
    }
}
