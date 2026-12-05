package com.tracenest.alert.controller;

import com.tracenest.alert.dto.*;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.alert.service.AlertEvaluationService;
import com.tracenest.alert.service.AlertManagementService;
import com.tracenest.alert.service.AlertRuleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * AlertController – REST API for alert rule configuration, alert lifecycle management,
 * manual rule evaluation, and alert summaries.
 */
@RestController
@RequestMapping("/v1/alerts")
@RequiredArgsConstructor
public class AlertController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "createdAt",
            "updatedAt",
            "lastTriggeredAt",
            "severity",
            "status",
            "serviceName",
            "occurrenceCount"
    );

    private final AlertRuleService alertRuleService;
    private final AlertManagementService alertManagementService;
    private final AlertEvaluationService alertEvaluationService;

    // ── Alert Rules ───────────────────────────────────────────────────────────

    @GetMapping("/rules")
    public ResponseEntity<List<AlertRuleResponse>> getAllRules() {
        return ResponseEntity.ok(alertRuleService.getAllRules());
    }

    @PostMapping("/rules")
    public ResponseEntity<AlertRuleResponse> createRule(@Valid @RequestBody AlertRuleCreateRequest request) {
        AlertRuleResponse created = alertRuleService.createRule(request);
        URI location = URI.create("/api/v1/alerts/rules/" + created.id());
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/rules/{id}")
    public ResponseEntity<AlertRuleResponse> getRuleById(@PathVariable UUID id) {
        return ResponseEntity.ok(alertRuleService.getRuleById(id));
    }

    @PutMapping("/rules/{id}")
    public ResponseEntity<AlertRuleResponse> updateRule(
            @PathVariable UUID id,
            @Valid @RequestBody AlertRuleUpdateRequest request
    ) {
        return ResponseEntity.ok(alertRuleService.updateRule(id, request));
    }

    @PatchMapping("/rules/{id}/toggle")
    public ResponseEntity<AlertRuleResponse> toggleRule(
            @PathVariable UUID id,
            @RequestParam boolean enabled
    ) {
        return ResponseEntity.ok(alertRuleService.toggleRule(id, enabled));
    }

    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Void> deleteRule(@PathVariable UUID id) {
        alertRuleService.deleteRule(id);
        return ResponseEntity.noContent().build();
    }

    // ── Alerts & Lifecycle ────────────────────────────────────────────────────

    @GetMapping
    public ResponseEntity<Page<AlertResponse>> getAlerts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) String serviceName
    ) {
        Pageable pageable = buildPageable(page, size, sortBy, sortDir);
        return ResponseEntity.ok(alertManagementService.getAlerts(status, severity, serviceName, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AlertResponse> getAlertById(@PathVariable UUID id) {
        return ResponseEntity.ok(alertManagementService.getAlertById(id));
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<AlertResponse> acknowledgeAlert(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) AlertActionRequest request
    ) {
        String actor = request != null ? request.actor() : null;
        return ResponseEntity.ok(alertManagementService.acknowledgeAlert(id, actor));
    }

    @PostMapping("/{id}/resolve")
    public ResponseEntity<AlertResponse> resolveAlert(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) AlertActionRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(alertManagementService.resolveAlert(id, note));
    }

    @PostMapping("/evaluate")
    public ResponseEntity<AlertEvaluationResultResponse> evaluateAllEnabledRules() {
        return ResponseEntity.ok(alertEvaluationService.evaluateRules(true));
    }

    @GetMapping("/summary")
    public ResponseEntity<AlertSummaryResponse> getAlertSummary() {
        return ResponseEntity.ok(alertManagementService.getSummary());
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
            throw new IllegalArgumentException("Invalid sort direction '%s'. Allowed: asc, desc".formatted(sortDir));
        }

        int boundedPage = Math.max(0, page);
        int boundedSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        return PageRequest.of(boundedPage, boundedSize, Sort.by(direction, sortBy));
    }
}
