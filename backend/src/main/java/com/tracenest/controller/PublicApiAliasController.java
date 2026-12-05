package com.tracenest.controller;

import com.tracenest.alert.controller.AlertController;
import com.tracenest.alert.dto.AlertResponse;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.dto.HealthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * PublicApiAliasController – Lightweight unversioned read aliases for common endpoints
 * (`/api/health` and `/api/alerts`) that delegate directly to their canonical `/api/v1/*` handlers
 * without duplicating business logic or validation.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Compatibility Aliases", description = "Short read-only aliases for /api/v1/health and /api/v1/alerts")
public class PublicApiAliasController {

    private final HealthController healthController;
    private final AlertController alertController;

    /**
     * Alias for {@code GET /api/v1/health}.
     */
    @GetMapping("/health")
    @Operation(summary = "Platform health alias", description = "Delegates directly to GET /api/v1/health.")
    public ResponseEntity<HealthResponse> healthAlias() {
        return healthController.health();
    }

    /**
     * Alias for {@code GET /api/v1/alerts}.
     */
    @GetMapping("/alerts")
    @Operation(summary = "Alerts list alias", description = "Delegates directly to GET /api/v1/alerts.")
    public ResponseEntity<Page<AlertResponse>> alertsAlias(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) String serviceName
    ) {
        return alertController.getAlerts(page, size, sortBy, sortDir, status, severity, serviceName);
    }
}
