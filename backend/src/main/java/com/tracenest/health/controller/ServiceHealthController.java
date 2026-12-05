package com.tracenest.health.controller;

import com.tracenest.health.dto.HealthCheckRecordResponse;
import com.tracenest.health.dto.ServiceHealthResponse;
import com.tracenest.health.dto.ServiceHealthSummaryResponse;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/**
 * ServiceHealthController – REST endpoints for registered microservice health monitoring.
 *
 * <p>Base path: {@code /api/v1/health} (context-path {@code /api}). Complements
 * {@link com.tracenest.controller.HealthController} ({@code GET /v1/health}).</p>
 */
@RestController
@RequestMapping("/v1/health")
@RequiredArgsConstructor
public class ServiceHealthController {

    private final ServiceHealthMonitoringService healthMonitoringService;

    /**
     * Get live health status details for all registered microservices.
     */
    @GetMapping("/services")
    public ResponseEntity<List<ServiceHealthResponse>> getAllServicesHealth() {
        return ResponseEntity.ok(healthMonitoringService.getAllServiceHealth());
    }

    /**
     * Get live health status details for a single registered microservice.
     */
    @GetMapping("/services/{serviceId}")
    public ResponseEntity<ServiceHealthResponse> getServiceHealth(@PathVariable UUID serviceId) {
        return ResponseEntity.ok(healthMonitoringService.getServiceHealth(serviceId));
    }

    /**
     * Trigger an immediate manual health check for one registered microservice.
     */
    @PostMapping("/services/{serviceId}/check")
    public ResponseEntity<ServiceHealthResponse> checkServiceHealth(@PathVariable UUID serviceId) {
        return ResponseEntity.ok(healthMonitoringService.checkServiceHealth(serviceId));
    }

    /**
     * Trigger an immediate manual health sweep across all registered microservices.
     */
    @PostMapping("/services/check-all")
    public ResponseEntity<List<ServiceHealthResponse>> checkAllServicesHealth() {
        return ResponseEntity.ok(healthMonitoringService.checkAllServices(true));
    }

    /**
     * Get aggregated UP, DOWN, DEGRADED, and UNKNOWN counts across registered services.
     */
    @GetMapping("/summary")
    public ResponseEntity<ServiceHealthSummaryResponse> getHealthSummary() {
        return ResponseEntity.ok(healthMonitoringService.getHealthSummary());
    }

    /**
     * Get historical health-check records for a service, ordered newest first.
     */
    @GetMapping("/services/{serviceId}/history")
    public ResponseEntity<List<HealthCheckRecordResponse>> getServiceHealthHistory(
            @PathVariable UUID serviceId,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to
    ) {
        return ResponseEntity.ok(
                healthMonitoringService.getServiceHealthHistory(
                        serviceId,
                        limit,
                        parseInstant(from, "from"),
                        parseInstant(to, "to")
                )
        );
    }

    private static Instant parseInstant(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid ISO-8601 timestamp for '%s': '%s'".formatted(name, raw));
        }
    }
}
