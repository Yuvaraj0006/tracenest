package com.tracenest.analysis.controller;

import com.tracenest.analysis.dto.TraceCompareRequest;
import com.tracenest.analysis.dto.TraceComparisonResponse;
import com.tracenest.analysis.service.TraceComparisonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * TraceComparisonController – REST API for comparing two distributed traces
 * (baseline Trace A vs. target Trace B) and returning rule-based evidence insights.
 */
@RestController
@RequestMapping("/v1/traces/compare")
@RequiredArgsConstructor
@Tag(name = "Trace Comparison", description = "Compare two traces across duration, total span time, critical paths, failures, and rule-based evidence")
public class TraceComparisonController {

    private final TraceComparisonService traceComparisonService;

    /**
     * Compare two traces by query parameters.
     *
     * @param traceA baseline trace identifier
     * @param traceB target trace identifier
     * @return 200 OK with comparison metrics and evidence-based summary
     */
    @GetMapping
    @Operation(
            summary = "Compare two traces (GET)",
            description = "Compares Trace A (baseline) and Trace B (target) across duration, spans, total span time per service, critical paths, errors, and an evidence-based rule-based summary."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Trace comparison computed"),
            @ApiResponse(responseCode = "400", description = "Missing or invalid trace ID parameter"),
            @ApiResponse(responseCode = "404", description = "One or both trace IDs were not found")
    })
    public ResponseEntity<TraceComparisonResponse> compareTracesGet(
            @RequestParam String traceA,
            @RequestParam String traceB
    ) {
        return ResponseEntity.ok(traceComparisonService.compareTraces(traceA, traceB));
    }

    /**
     * Compare two traces via JSON request body.
     *
     * @param request validated comparison request containing traceA and traceB
     * @return 200 OK with comparison metrics and evidence-based summary
     */
    @PostMapping
    @Operation(
            summary = "Compare two traces (POST)",
            description = "Validates traceA and traceB in JSON body and returns the trace comparison report with an evidence-based rule-based summary."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Trace comparison computed"),
            @ApiResponse(responseCode = "400", description = "Blank or malformed trace IDs"),
            @ApiResponse(responseCode = "404", description = "One or both trace IDs were not found")
    })
    public ResponseEntity<TraceComparisonResponse> compareTracesPost(
            @Valid @RequestBody TraceCompareRequest request
    ) {
        return ResponseEntity.ok(traceComparisonService.compareTraces(request.traceA(), request.traceB()));
    }
}
