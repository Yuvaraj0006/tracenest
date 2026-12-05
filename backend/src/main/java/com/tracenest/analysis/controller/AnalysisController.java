package com.tracenest.analysis.controller;

import com.tracenest.analysis.dto.ErrorAnalysisResponse;
import com.tracenest.analysis.dto.ServicePerformanceResponse;
import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.service.TraceAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * AnalysisController – REST API exposing trace, service performance, slow-span,
 * and error analysis insights.
 */
@RestController
@RequestMapping("/v1/analysis")
@RequiredArgsConstructor
public class AnalysisController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ALLOWED_SPAN_SORT_FIELDS = Set.of(
            "durationMs",
            "startTime",
            "endTime",
            "serviceName",
            "operationName",
            "traceId"
    );

    private final TraceAnalysisService traceAnalysisService;

    /**
     * Analyze a specific distributed trace including execution times, errors,
     * and parent-child span hierarchy completeness.
     *
     * @param traceId distributed trace identifier
     * @return 200 OK with detailed trace analysis
     */
    @GetMapping("/traces/{traceId}")
    public ResponseEntity<TraceAnalysisResponse> analyzeTrace(@PathVariable String traceId) {
        return ResponseEntity.ok(traceAnalysisService.analyzeTrace(traceId));
    }

    /**
     * Retrieve aggregated performance statistics for all registered microservices.
     *
     * @return 200 OK with per-service performance metrics
     */
    @GetMapping("/services")
    public ResponseEntity<List<ServicePerformanceResponse>> analyzeServices() {
        return ResponseEntity.ok(traceAnalysisService.analyzeServicesPerformance());
    }

    /**
     * Retrieve slowest spans with configurable pagination, sorting, and minimum duration threshold.
     *
     * @param page          0-based page index (default: 0)
     * @param size          page size (default: 20, max: 100)
     * @param sortBy        field to sort by (default: durationMs)
     * @param sortDir       sort direction asc/desc (default: desc)
     * @param minDurationMs optional minimum span duration filter in milliseconds
     * @return 200 OK with paginated slow spans
     */
    @GetMapping("/slow-spans")
    public ResponseEntity<Page<SpanAnalysisResponse>> getSlowSpans(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "durationMs") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) Long minDurationMs
    ) {
        if (!ALLOWED_SPAN_SORT_FIELDS.contains(sortBy)) {
            throw new IllegalArgumentException(
                    "Invalid sort field '%s'. Allowed fields: %s".formatted(sortBy, ALLOWED_SPAN_SORT_FIELDS)
            );
        }

        Sort.Direction direction;
        if ("asc".equalsIgnoreCase(sortDir)) {
            direction = Sort.Direction.ASC;
        } else if ("desc".equalsIgnoreCase(sortDir)) {
            direction = Sort.Direction.DESC;
        } else {
            throw new IllegalArgumentException("Invalid sortDir '%s'. Must be 'asc' or 'desc'".formatted(sortDir));
        }

        int boundedPage = Math.max(0, page);
        int boundedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, Sort.by(direction, sortBy));

        return ResponseEntity.ok(traceAnalysisService.getSlowestSpans(pageable, minDurationMs));
    }

    /**
     * Retrieve system-wide and per-service error statistics.
     *
     * @param limit maximum number of recent failed trace/span samples (default: 10, max: 50)
     * @return 200 OK with error statistics
     */
    @GetMapping("/errors")
    public ResponseEntity<ErrorAnalysisResponse> analyzeErrors(
            @RequestParam(defaultValue = "10") int limit
    ) {
        return ResponseEntity.ok(traceAnalysisService.analyzeErrors(limit));
    }
}
