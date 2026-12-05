package com.tracenest.alert.service;

import com.tracenest.alert.dto.AlertEvaluationResultResponse;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.alert.model.AlertingProperties;
import com.tracenest.analysis.model.ServiceTraceAggregate;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.AlertRuleEntity;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.IncidentEntity;
import com.tracenest.health.dto.ServiceHealthResponse;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.rca.model.IncidentStatus;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AlertRuleRepository;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.IncidentRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AlertEvaluationService – Evaluates configured alert rules against live service health checks,
 * distributed trace aggregates, and detected critical anomalies with deduplication and cooldowns.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertEvaluationService {

    private static final List<AlertStatus> OPEN_STATUSES = List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED);

    private final AlertRuleRepository alertRuleRepository;
    private final AlertRepository alertRepository;
    private final AnomalyRepository anomalyRepository;
    private final IncidentRepository incidentRepository;
    private final TraceRepository traceRepository;
    private final ServiceHealthMonitoringService healthMonitoringService;
    private final NotificationService notificationService;
    private final AlertingProperties alertingProperties;

    private final AtomicBoolean evaluationRunning = new AtomicBoolean(false);

    /**
     * Evaluates enabled alert rules whose evaluation interval has elapsed, or all enabled rules when {@code forceAll} is true.
     */
    public AlertEvaluationResultResponse evaluateRules(boolean forceAll) {
        Instant now = Instant.now();
        if (!evaluationRunning.compareAndSet(false, true)) {
            log.debug("Alert evaluation skipped because another evaluation cycle is already running");
            return new AlertEvaluationResultResponse(0, 0, 0, 0, 0, true, now);
        }

        try {
            List<AlertRuleEntity> enabledRules = alertRuleRepository.findByEnabledTrue();
            if (enabledRules.isEmpty()) {
                return new AlertEvaluationResultResponse(0, 0, 0, 0, 0, false, now);
            }

            List<AlertRuleEntity> dueRules = enabledRules.stream()
                    .filter(rule -> forceAll || isRuleDue(rule, now))
                    .toList();

            if (dueRules.isEmpty()) {
                return new AlertEvaluationResultResponse(0, 0, 0, 0, 0, false, now);
            }

            TelemetrySnapshot snapshot = loadTelemetrySnapshot(now);

            int alertsCreated = 0;
            int alertsUpdated = 0;
            int alertsResolved = 0;
            int notificationsCreated = 0;

            for (AlertRuleEntity rule : dueRules) {
                RuleEvalStats stats = evaluateSingleRule(rule, snapshot, now);
                alertsCreated += stats.created;
                alertsUpdated += stats.updated;
                alertsResolved += stats.resolved;
                notificationsCreated += stats.notifications;

                rule.setLastEvaluatedAt(now);
            }

            alertRuleRepository.saveAll(dueRules);

            if (alertsCreated > 0 || alertsResolved > 0) {
                log.info("Alert evaluation completed: rules={}, created={}, updated={}, resolved={}, notifications={}",
                        dueRules.size(), alertsCreated, alertsUpdated, alertsResolved, notificationsCreated);
            }

            return new AlertEvaluationResultResponse(
                    dueRules.size(),
                    alertsCreated,
                    alertsUpdated,
                    alertsResolved,
                    notificationsCreated,
                    false,
                    now
            );
        } finally {
            evaluationRunning.set(false);
        }
    }

    private boolean isRuleDue(AlertRuleEntity rule, Instant now) {
        if (rule.getLastEvaluatedAt() == null) {
            return true;
        }
        long intervalSeconds = Math.max(10L, rule.getEvaluationIntervalSeconds() != null ? rule.getEvaluationIntervalSeconds() : 60L);
        return Duration.between(rule.getLastEvaluatedAt(), now).getSeconds() >= intervalSeconds;
    }

    private TelemetrySnapshot loadTelemetrySnapshot(Instant now) {
        Map<String, ServiceHealthResponse> healthByService = healthMonitoringService.getAllServiceHealth().stream()
                .collect(Collectors.toMap(
                        ServiceHealthResponse::serviceName,
                        Function.identity(),
                        (first, second) -> first,
                        LinkedHashMap::new
                ));

        int traceWindowMinutes = Math.max(1, alertingProperties.getEvaluation().getTraceWindowMinutes());
        Instant traceSince = now.minus(Duration.ofMinutes(traceWindowMinutes));
        Map<String, ServiceTraceAggregate> tracesByService = traceRepository.aggregateServiceTraceStatsSince(traceSince)
                .stream()
                .collect(Collectors.toMap(
                        ServiceTraceAggregate::serviceName,
                        Function.identity(),
                        (first, second) -> first,
                        LinkedHashMap::new
                ));

        int anomalyMinutes = Math.max(1, alertingProperties.getEvaluation().getAnomalyLookbackMinutes());
        Instant anomalySince = now.minus(Duration.ofMinutes(anomalyMinutes));
        Set<UUID> resolvedIncidentIds = incidentRepository.findAll().stream()
                .filter(inc -> inc.getStatus() == IncidentStatus.RESOLVED)
                .map(IncidentEntity::getId)
                .collect(Collectors.toSet());

        Map<String, List<AnomalyEntity>> criticalAnomaliesByService = anomalyRepository
                .findByDetectedAtBetweenOrderByDetectedAtAsc(anomalySince, now)
                .stream()
                .filter(a -> a.getSeverity() == AnomalySeverity.CRITICAL)
                .filter(a -> a.getIncidentId() == null || !resolvedIncidentIds.contains(a.getIncidentId()))
                .collect(Collectors.groupingBy(AnomalyEntity::getServiceName, LinkedHashMap::new, Collectors.toList()));

        Set<String> allKnownServices = new LinkedHashSet<>();
        allKnownServices.addAll(healthByService.keySet());
        allKnownServices.addAll(tracesByService.keySet());
        allKnownServices.addAll(criticalAnomaliesByService.keySet());

        return new TelemetrySnapshot(healthByService, tracesByService, criticalAnomaliesByService, allKnownServices);
    }

    private RuleEvalStats evaluateSingleRule(AlertRuleEntity rule, TelemetrySnapshot snapshot, Instant now) {
        RuleEvalStats stats = new RuleEvalStats();
        List<AlertEntity> openAlertsForRule = alertRepository.findByRuleIdAndStatusIn(rule.getId(), OPEN_STATUSES);
        Map<String, AlertEntity> openByDedupKey = new LinkedHashMap<>();
        for (AlertEntity alert : openAlertsForRule) {
            openByDedupKey.putIfAbsent(alert.getDeduplicationKey(), alert);
        }

        Map<String, AlertEntity> latestResolvedByDedupKey = new LinkedHashMap<>();
        if (rule.getCooldownSeconds() != null && rule.getCooldownSeconds() > 0) {
            List<AlertEntity> resolvedAlertsForRule =
                    alertRepository.findByRuleIdAndStatusOrderByResolvedAtDesc(rule.getId(), AlertStatus.RESOLVED);
            for (AlertEntity resolved : resolvedAlertsForRule) {
                latestResolvedByDedupKey.putIfAbsent(resolved.getDeduplicationKey(), resolved);
            }
        }

        Set<String> candidateServices = new LinkedHashSet<>();
        if (rule.getTargetServiceName() != null && !rule.getTargetServiceName().isBlank()) {
            candidateServices.add(rule.getTargetServiceName().trim());
        } else {
            candidateServices.addAll(snapshot.allKnownServices);
            openAlertsForRule.forEach(a -> candidateServices.add(a.getServiceName()));
        }

        List<AlertEntity> alertsToUpdate = new ArrayList<>();
        boolean isHealthRule = rule.getConditionType() == AlertConditionType.SERVICE_DOWN
                || rule.getConditionType() == AlertConditionType.SERVICE_DEGRADED
                || rule.getConditionType() == AlertConditionType.HIGH_SERVICE_RESPONSE_TIME;
        boolean hasExplicitTarget = rule.getTargetServiceName() != null && !rule.getTargetServiceName().isBlank();
        boolean excludeDemoHealthServices = isHealthRule
                && !hasExplicitTarget
                && !alertingProperties.getEvaluation().isIncludeDemoServices();

        for (String serviceName : candidateServices) {
            boolean demoService = isDemoService(serviceName, snapshot);
            if (excludeDemoHealthServices && demoService) {
                continue;
            }
            ConditionOutcome outcome = evaluateCondition(rule, serviceName, snapshot);
            String dedupKey = buildDeduplicationKey(rule, serviceName);
            AlertEntity existingOpen = openByDedupKey.get(dedupKey);

            if (outcome.type == OutcomeType.INSUFFICIENT_DATA) {
                continue;
            }

            if (outcome.type == OutcomeType.VIOLATED) {
                if (existingOpen != null) {
                    boolean meaningfulChange = !Objects.equals(existingOpen.getObservedValue(), outcome.observedValue);
                    existingOpen.setOccurrenceCount((existingOpen.getOccurrenceCount() != null ? existingOpen.getOccurrenceCount() : 1) + 1);
                    existingOpen.setLastTriggeredAt(now);
                    existingOpen.setUpdatedAt(now);
                    if (meaningfulChange) {
                        existingOpen.setObservedValue(outcome.observedValue);
                        existingOpen.setMessage(outcome.message);
                    }
                    alertsToUpdate.add(existingOpen);
                    stats.updated++;
                    continue;
                }

                // Respect cooldown period after a recent RESOLVED alert before creating a new alert
                if (isInCooldown(latestResolvedByDedupKey.get(dedupKey), rule.getCooldownSeconds(), now)) {
                    log.debug("Suppressing alert for '{}' on '{}' due to active cooldown",
                            rule.getRuleName(), serviceName);
                    continue;
                }

                AlertEntity created = AlertEntity.builder()
                        .ruleId(rule.getId())
                        .ruleName(rule.getRuleName())
                        .conditionType(rule.getConditionType())
                        .serviceName(serviceName)
                        .title(truncate(outcome.title, 200))
                        .message(truncate(outcome.message, 1000))
                        .severity(rule.getSeverity())
                        .status(AlertStatus.ACTIVE)
                        .deduplicationKey(dedupKey)
                        .observedValue(outcome.observedValue)
                        .thresholdValue(rule.getThresholdValue())
                        .metricUnit(outcome.metricUnit)
                        .relatedAnomalyId(outcome.relatedAnomalyId)
                        .occurrenceCount(1)
                        .demo(demoService || isDemoRule(rule))
                        .createdAt(now)
                        .updatedAt(now)
                        .lastTriggeredAt(now)
                        .build();

                AlertEntity saved = alertRepository.save(created);
                notificationService.notifyAlertTriggered(saved);
                stats.created++;
                stats.notifications++;
            } else if (outcome.type == OutcomeType.CLEAR && existingOpen != null) {
                existingOpen.setStatus(AlertStatus.RESOLVED);
                existingOpen.setResolvedAt(now);
                existingOpen.setUpdatedAt(now);
                existingOpen.setResolutionNote(truncate(outcome.message, 500));

                AlertEntity resolved = alertRepository.save(existingOpen);
                notificationService.notifyAlertResolved(resolved);
                stats.resolved++;
                stats.notifications++;
            }
        }

        if (!alertsToUpdate.isEmpty()) {
            alertRepository.saveAll(alertsToUpdate);
        }

        return stats;
    }

    private ConditionOutcome evaluateCondition(
            AlertRuleEntity rule,
            String serviceName,
            TelemetrySnapshot snapshot
    ) {
        double threshold = rule.getThresholdValue() != null ? rule.getThresholdValue() : 1.0;

        return switch (rule.getConditionType()) {
            case SERVICE_DOWN -> {
                ServiceHealthResponse health = snapshot.healthByService.get(serviceName);
                if (health == null || health.healthStatus() == null || health.healthStatus() == ServiceHealthStatus.UNKNOWN) {
                    yield ConditionOutcome.insufficientData();
                }
                if (health.healthStatus() == ServiceHealthStatus.DOWN) {
                    String err = health.lastErrorMessage() != null ? " — " + health.lastErrorMessage() : "";
                    yield ConditionOutcome.violated(
                            1.0,
                            "status",
                            "Service DOWN: " + serviceName,
                            "Health monitoring reported service '" + serviceName + "' as DOWN" + err,
                            null
                    );
                }
                yield ConditionOutcome.clear("Service '" + serviceName + "' recovered to " + health.healthStatus());
            }

            case SERVICE_DEGRADED -> {
                ServiceHealthResponse health = snapshot.healthByService.get(serviceName);
                if (health == null || health.healthStatus() == null || health.healthStatus() == ServiceHealthStatus.UNKNOWN) {
                    yield ConditionOutcome.insufficientData();
                }
                if (health.healthStatus() == ServiceHealthStatus.DEGRADED) {
                    String err = health.lastErrorMessage() != null ? " — " + health.lastErrorMessage() : "";
                    yield ConditionOutcome.violated(
                            1.0,
                            "status",
                            "Service DEGRADED: " + serviceName,
                            "Health monitoring reported service '" + serviceName + "' as DEGRADED" + err,
                            null
                    );
                }
                yield ConditionOutcome.clear("Service '" + serviceName + "' exited DEGRADED state (now " + health.healthStatus() + ")");
            }

            case HIGH_SERVICE_RESPONSE_TIME -> {
                ServiceHealthResponse health = snapshot.healthByService.get(serviceName);
                if (health == null || health.healthStatus() == ServiceHealthStatus.UNKNOWN || health.responseTimeMs() == null) {
                    yield ConditionOutcome.insufficientData();
                }
                double observedMs = health.responseTimeMs().doubleValue();
                if (observedMs >= threshold) {
                    yield ConditionOutcome.violated(
                            observedMs,
                            "ms",
                            "High Service Health Latency: " + serviceName,
                            "Health-check response time for '%s' is %.0f ms (threshold %.0f ms)"
                                    .formatted(serviceName, observedMs, threshold),
                            null
                    );
                }
                yield ConditionOutcome.clear(
                        "Health-check response time for '%s' normalized to %.0f ms (threshold %.0f ms)"
                                .formatted(serviceName, observedMs, threshold)
                );
            }

            case HIGH_ERROR_RATE -> {
                ServiceTraceAggregate stats = snapshot.tracesByService.get(serviceName);
                if (stats == null || stats.totalRequests() <= 0) {
                    yield ConditionOutcome.insufficientData();
                }
                double errorPct = roundTwoDecimals((stats.errorCount() * 100.0) / stats.totalRequests());
                if (errorPct >= threshold) {
                    yield ConditionOutcome.violated(
                            errorPct,
                            "%",
                            "High Error Rate: " + serviceName,
                            "HTTP error rate for '%s' reached %.2f%% (%d/%d requests; threshold %.2f%%)"
                                    .formatted(serviceName, errorPct, stats.errorCount(), stats.totalRequests(), threshold),
                            null
                    );
                }
                yield ConditionOutcome.clear(
                        "HTTP error rate for '%s' recovered to %.2f%% (threshold %.2f%%)"
                                .formatted(serviceName, errorPct, threshold)
                );
            }

            case HIGH_REQUEST_LATENCY -> {
                ServiceTraceAggregate stats = snapshot.tracesByService.get(serviceName);
                if (stats == null || stats.totalRequests() <= 0) {
                    yield ConditionOutcome.insufficientData();
                }
                double avgLatencyMs = roundTwoDecimals(stats.averageResponseTimeMs());
                if (avgLatencyMs >= threshold) {
                    yield ConditionOutcome.violated(
                            avgLatencyMs,
                            "ms",
                            "High Request Latency: " + serviceName,
                            "Average trace latency for '%s' is %.2f ms across %d requests (threshold %.2f ms)"
                                    .formatted(serviceName, avgLatencyMs, stats.totalRequests(), threshold),
                            null
                    );
                }
                yield ConditionOutcome.clear(
                        "Average request latency for '%s' recovered to %.2f ms (threshold %.2f ms)"
                                .formatted(serviceName, avgLatencyMs, threshold)
                );
            }

            case CRITICAL_ANOMALY -> {
                List<AnomalyEntity> anomalies = snapshot.criticalAnomaliesByService.getOrDefault(serviceName, List.of());
                double count = anomalies.size();
                if (count >= threshold) {
                    AnomalyEntity latest = anomalies.get(anomalies.size() - 1);
                    yield ConditionOutcome.violated(
                            count,
                            "anomalies",
                            "Critical Anomaly Detected: " + serviceName,
                            "Detected %.0f unresolved CRITICAL anomaly event(s) for '%s': %s"
                                    .formatted(count, serviceName, latest.getExplanation()),
                            latest.getId()
                    );
                }
                yield ConditionOutcome.clear(
                        "No active unresolved CRITICAL anomalies remain for '%s'".formatted(serviceName)
                );
            }
        };
    }

    private boolean isInCooldown(AlertEntity lastResolved, Integer cooldownSeconds, Instant now) {
        if (lastResolved == null || cooldownSeconds == null || cooldownSeconds <= 0) {
            return false;
        }
        return lastResolved.getResolvedAt() != null
                && lastResolved.getResolvedAt().plusSeconds(cooldownSeconds).isAfter(now);
    }

    private String buildDeduplicationKey(AlertRuleEntity rule, String serviceName) {
        return rule.getId() + "::" + rule.getConditionType().name() + "::" + serviceName.toLowerCase(Locale.ROOT);
    }

    private boolean isDemoService(String serviceName, TelemetrySnapshot snapshot) {
        ServiceHealthResponse health = snapshot.healthByService.get(serviceName);
        return health != null && health.demo();
    }

    private boolean isDemoRule(AlertRuleEntity rule) {
        return rule.getRuleName() != null && rule.getRuleName().trim().startsWith("[DEMO]");
    }

    private double roundTwoDecimals(double val) {
        return Math.round(val * 100.0) / 100.0;
    }

    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen - 3) + "...";
    }

    private enum OutcomeType {
        VIOLATED,
        CLEAR,
        INSUFFICIENT_DATA
    }

    private record ConditionOutcome(
            OutcomeType type,
            Double observedValue,
            String metricUnit,
            String title,
            String message,
            UUID relatedAnomalyId
    ) {
        static ConditionOutcome violated(double observed, String unit, String title, String message, UUID anomalyId) {
            return new ConditionOutcome(OutcomeType.VIOLATED, observed, unit, title, message, anomalyId);
        }

        static ConditionOutcome clear(String message) {
            return new ConditionOutcome(OutcomeType.CLEAR, null, null, null, message, null);
        }

        static ConditionOutcome insufficientData() {
            return new ConditionOutcome(OutcomeType.INSUFFICIENT_DATA, null, null, null, null, null);
        }
    }

    private record TelemetrySnapshot(
            Map<String, ServiceHealthResponse> healthByService,
            Map<String, ServiceTraceAggregate> tracesByService,
            Map<String, List<AnomalyEntity>> criticalAnomaliesByService,
            Set<String> allKnownServices
    ) {
    }

    private static final class RuleEvalStats {
        int created;
        int updated;
        int resolved;
        int notifications;
    }
}
