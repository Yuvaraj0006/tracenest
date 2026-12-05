package com.tracenest.controller;

import com.tracenest.tracing.collector.TraceRetrievalService;
import com.tracenest.tracing.model.SpanResponse;
import com.tracenest.tracing.model.TraceDetailResponse;
import com.tracenest.tracing.model.TraceFilterCriteria;
import com.tracenest.tracing.model.TraceSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * TraceController – REST API for querying stored distributed traces and spans.
 */
@RestController
@RequestMapping("/v1/traces")
@RequiredArgsConstructor
@Tag(name = "Traces", description = "Query distributed traces and spans")
public class TraceController {

    private final TraceRetrievalService traceRetrievalService;

    /**
     * Retrieve stored traces with optional filtering (service, traceId, status,
     * environment, time range, or search query) and newest-first pagination.
     */
    @GetMapping
    @Operation(summary = "List traces", description = "Returns paginated traces with optional filtering.")
    public ResponseEntity<Page<TraceSummaryResponse>> getAllTraces(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String service,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String q
    ) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.min(Math.max(1, size), 100);
        Pageable pageable = PageRequest.of(boundedPage, boundedSize, Sort.by(Sort.Direction.DESC, "timestamp"));

        TraceFilterCriteria filter = new TraceFilterCriteria(
                service,
                traceId,
                status,
                environment,
                parseInstant(from, "from"),
                parseInstant(to, "to"),
                q
        );

        if (filter.isEmpty()) {
            return ResponseEntity.ok(traceRetrievalService.getTraces(pageable));
        }
        return ResponseEntity.ok(traceRetrievalService.getTraces(filter, pageable));
    }

    private static Instant parseInstant(String raw, String paramName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(
                    "Invalid ISO-8601 timestamp for '%s': '%s'".formatted(paramName, raw)
            );
        }
    }

    /**
     * Retrieve a specific trace and all associated spans by trace ID.
     *
     * @param traceId the 32-character hexadecimal trace identifier
     * @return 200 OK with trace details and spans
     */
    @GetMapping("/{traceId}")
    @Operation(summary = "Get trace by ID", description = "Returns trace metadata and associated spans.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Trace found"),
            @ApiResponse(responseCode = "404", description = "Trace not found")
    })
    public ResponseEntity<TraceDetailResponse> getTraceById(@PathVariable String traceId) {
        return ResponseEntity.ok(traceRetrievalService.getTraceByTraceId(traceId));
    }

    /**
     * Retrieve the ordered flat list of spans belonging to a trace ID.
     *
     * @param traceId the 32-character hexadecimal trace identifier
     * @return 200 OK with ordered spans, or 404 when the trace does not exist
     */
    @GetMapping("/{traceId}/spans")
    @Operation(summary = "Get spans for trace", description = "Returns the chronologically ordered flat list of spans for a trace ID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Spans returned"),
            @ApiResponse(responseCode = "404", description = "Trace not found")
    })
    public ResponseEntity<List<SpanResponse>> getTraceSpans(@PathVariable String traceId) {
        return ResponseEntity.ok(traceRetrievalService.getSpansByTraceId(traceId));
    }
}
