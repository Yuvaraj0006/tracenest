package com.tracenest.rca.controller;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.rca.dto.RootCauseAnalysisResponse;
import com.tracenest.rca.model.IncidentStatus;
import com.tracenest.rca.service.RootCauseAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

/**
 * RcaController – REST API exposing incident management and evidence-based
 * Root Cause Analysis (RCA) investigations.
 */
@RestController
@RequestMapping("/v1/rca")
@RequiredArgsConstructor
public class RcaController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "analysisTimestamp",
            "createdAt",
            "severity",
            "confidenceScore",
            "status"
    );

    private final RootCauseAnalysisService rcaService;

    /**
     * Retrieve all RCA incidents with pagination, sorting, and optional status/severity filtering.
     */
    @GetMapping("/incidents")
    public ResponseEntity<Page<RootCauseAnalysisResponse>> getIncidents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "analysisTimestamp") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) IncidentStatus status,
            @RequestParam(required = false) AnomalySeverity severity
    ) {
        if (!ALLOWED_SORT_FIELDS.contains(sortBy)) {
            throw new IllegalArgumentException(
                    "Invalid sort field '%s'. Allowed fields: %s".formatted(sortBy, ALLOWED_SORT_FIELDS)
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

        return ResponseEntity.ok(rcaService.getIncidents(status, severity, pageable));
    }

    /**
     * Retrieve detailed RCA findings for a specific grouped incident.
     */
    @GetMapping("/incidents/{incidentId}")
    public ResponseEntity<RootCauseAnalysisResponse> getIncidentById(@PathVariable UUID incidentId) {
        return ResponseEntity.ok(rcaService.getIncidentById(incidentId));
    }

    /**
     * Start or refresh Root Cause Analysis for a detected anomaly.
     */
    @PostMapping("/analyze/{anomalyId}")
    public ResponseEntity<RootCauseAnalysisResponse> analyzeAnomaly(@PathVariable UUID anomalyId) {
        return ResponseEntity.ok(rcaService.analyzeAnomaly(anomalyId));
    }

    /**
     * Retrieve the RCA result previously generated for an anomaly.
     */
    @GetMapping("/anomalies/{anomalyId}")
    public ResponseEntity<RootCauseAnalysisResponse> getRcaForAnomaly(@PathVariable UUID anomalyId) {
        return ResponseEntity.ok(rcaService.getRcaForAnomaly(anomalyId));
    }
}
