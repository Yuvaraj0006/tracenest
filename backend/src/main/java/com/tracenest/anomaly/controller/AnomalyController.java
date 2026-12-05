package com.tracenest.anomaly.controller;

import com.tracenest.anomaly.dto.AnomalyResponse;
import com.tracenest.anomaly.dto.AnomalySummaryResponse;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.anomaly.service.AnomalyQueryService;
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
 * AnomalyController – REST API for querying, filtering, and summarizing detected anomalies.
 */
@RestController
@RequestMapping("/v1/anomalies")
@RequiredArgsConstructor
public class AnomalyController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "detectedAt",
            "lastSeenAt",
            "severity",
            "serviceName",
            "anomalyType",
            "observedValue",
            "deviationScore",
            "occurrenceCount"
    );

    private final AnomalyQueryService anomalyQueryService;

    /**
     * List detected anomalies with pagination, sorting, and optional filtering.
     */
    @GetMapping
    public ResponseEntity<Page<AnomalyResponse>> getAllAnomalies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "detectedAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) String serviceName,
            @RequestParam(required = false) AnomalySeverity severity,
            @RequestParam(required = false) AnomalyType type
    ) {
        Pageable pageable = buildPageable(page, size, sortBy, sortDir);
        return ResponseEntity.ok(anomalyQueryService.getAnomalies(serviceName, severity, type, pageable));
    }

    /**
     * Retrieve detailed information for a specific detected anomaly.
     */
    @GetMapping("/{id}")
    public ResponseEntity<AnomalyResponse> getAnomalyById(@PathVariable UUID id) {
        return ResponseEntity.ok(anomalyQueryService.getAnomalyById(id));
    }

    /**
     * Retrieve detected anomalies scoped to a specific microservice with pagination and filtering.
     */
    @GetMapping("/services/{serviceName}")
    public ResponseEntity<Page<AnomalyResponse>> getAnomaliesByService(
            @PathVariable String serviceName,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "detectedAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) AnomalySeverity severity,
            @RequestParam(required = false) AnomalyType type
    ) {
        Pageable pageable = buildPageable(page, size, sortBy, sortDir);
        return ResponseEntity.ok(anomalyQueryService.getAnomaliesForService(serviceName, severity, type, pageable));
    }

    /**
     * Retrieve aggregated anomaly counts grouped by severity, type, and service.
     */
    @GetMapping("/summary")
    public ResponseEntity<AnomalySummaryResponse> getAnomalySummary() {
        return ResponseEntity.ok(anomalyQueryService.getSummary());
    }

    private Pageable buildPageable(int page, int size, String sortBy, String sortDir) {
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
        return PageRequest.of(boundedPage, boundedSize, Sort.by(direction, sortBy));
    }
}
