package com.tracenest.tracing.collector;

import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.AlertRuleEntity;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.IncidentEntity;
import com.tracenest.entity.NotificationEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.health.service.ServiceHealthSnapshotStore;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AlertRuleRepository;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.HealthCheckRecordRepository;
import com.tracenest.repository.IncidentRepository;
import com.tracenest.repository.NotificationRepository;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Selectively inspects and deletes ONLY telemetry, alerts, rules, and registered services
 * tagged as demo data (`is_demo = true` or `[DEMO] ` prefix) while preserving all real data.
 */
@Service
@RequiredArgsConstructor
public class DemoDataCleanupService {

    public static final String DEMO_RULE_PREFIX = "[DEMO] ";

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final AnomalyRepository anomalyRepository;
    private final IncidentRepository incidentRepository;
    private final AlertRepository alertRepository;
    private final AlertRuleRepository alertRuleRepository;
    private final NotificationRepository notificationRepository;
    private final ServiceRepository serviceRepository;
    private final HealthCheckRecordRepository healthCheckRecordRepository;
    private final ServiceHealthSnapshotStore healthSnapshotStore;

    public record DemoStatusResponse(long demoTraces, long demoServices) {}

    public record DemoCleanupResponse(
            long deletedTraces,
            long deletedSpans,
            long deletedAnomalies,
            long deletedIncidents,
            long deletedAlerts,
            long deletedNotifications,
            long deletedDemoRules,
            long deletedServices,
            long deletedHealthCheckRecords
    ) {}

    @Transactional(readOnly = true)
    public DemoStatusResponse getStatus() {
        return new DemoStatusResponse(
                traceRepository.countByDemoTrue(),
                serviceRepository.countByDemoTrue()
        );
    }

    @Transactional
    public DemoCleanupResponse deleteOnlyDemoData() {
        List<TraceEntity> demoTraces = traceRepository.findByDemoTrue();
        Set<String> demoTraceIds = new HashSet<>();
        for (TraceEntity trace : demoTraces) {
            if (trace.getTraceId() != null) {
                demoTraceIds.add(trace.getTraceId());
            }
        }

        // Delete anomalies whose relatedTraceIds reference any demo trace
        List<AnomalyEntity> demoAnomalies = demoTraceIds.isEmpty()
                ? List.of()
                : anomalyRepository.findAll().stream()
                        .filter(a -> a.getRelatedTraceIds() != null
                                && a.getRelatedTraceIds().stream().anyMatch(demoTraceIds::contains))
                        .toList();
        Set<UUID> demoAnomalyIds = new HashSet<>();
        for (AnomalyEntity anomaly : demoAnomalies) {
            demoAnomalyIds.add(anomaly.getId());
        }

        // Delete incidents tied to demo anomalies or demo trace IDs
        List<IncidentEntity> demoIncidents = (demoAnomalyIds.isEmpty() && demoTraceIds.isEmpty())
                ? List.of()
                : incidentRepository.findAll().stream()
                        .filter(inc -> demoAnomalyIds.contains(inc.getPrimaryAnomalyId())
                                || (inc.getExaminedTraceIds() != null
                                        && inc.getExaminedTraceIds().stream().anyMatch(demoTraceIds::contains)))
                        .toList();

        // Delete demo alert rules ([DEMO] prefix) and alerts tied to demo rules, demo anomalies, or flagged demo
        List<AlertRuleEntity> demoRules = alertRuleRepository.findAll().stream()
                .filter(rule -> rule.getRuleName() != null && rule.getRuleName().startsWith(DEMO_RULE_PREFIX))
                .toList();
        Set<UUID> demoRuleIds = new HashSet<>();
        for (AlertRuleEntity rule : demoRules) {
            demoRuleIds.add(rule.getId());
        }

        List<AlertEntity> demoAlerts = alertRepository.findAll().stream()
                .filter(alert -> alert.isDemo()
                        || (alert.getRuleId() != null && demoRuleIds.contains(alert.getRuleId()))
                        || (alert.getRuleName() != null && alert.getRuleName().startsWith(DEMO_RULE_PREFIX))
                        || (alert.getRelatedAnomalyId() != null && demoAnomalyIds.contains(alert.getRelatedAnomalyId())))
                .toList();
        Set<UUID> demoAlertIds = new HashSet<>();
        for (AlertEntity alert : demoAlerts) {
            demoAlertIds.add(alert.getId());
        }

        List<NotificationEntity> demoNotifications = demoAlertIds.isEmpty()
                ? List.of()
                : notificationRepository.findAll().stream()
                        .filter(n -> demoAlertIds.contains(n.getAlertId()))
                        .toList();

        if (!demoNotifications.isEmpty()) {
            notificationRepository.deleteAllInBatch(demoNotifications);
        }
        if (!demoAlerts.isEmpty()) {
            alertRepository.deleteAllInBatch(demoAlerts);
        }
        if (!demoRules.isEmpty()) {
            alertRuleRepository.deleteAllInBatch(demoRules);
        }
        if (!demoIncidents.isEmpty()) {
            incidentRepository.deleteAllInBatch(demoIncidents);
        }
        if (!demoAnomalies.isEmpty()) {
            anomalyRepository.deleteAllInBatch(demoAnomalies);
        }

        long deletedSpans = spanRepository.deleteByDemoTrue();
        if (!demoTraceIds.isEmpty()) {
            deletedSpans += spanRepository.deleteByTraceIdIn(demoTraceIds);
        }
        long deletedTraces = demoTraces.size();
        if (!demoTraces.isEmpty()) {
            traceRepository.deleteByDemoTrue();
        }

        // Delete demo services; child health_check_records are removed via ON DELETE CASCADE
        List<ServiceEntity> demoServices = serviceRepository.findByDemoTrue();
        long deletedHealthCheckRecords = 0;
        long deletedServices = 0;
        if (!demoServices.isEmpty()) {
            List<UUID> demoServiceIds = demoServices.stream()
                    .map(ServiceEntity::getId)
                    .toList();
            deletedHealthCheckRecords = healthCheckRecordRepository.countByServiceIdIn(demoServiceIds);
            deletedServices = serviceRepository.deleteDemoServices();
            for (UUID id : demoServiceIds) {
                healthSnapshotStore.evict(id);
            }
        }

        return new DemoCleanupResponse(
                deletedTraces,
                deletedSpans,
                demoAnomalies.size(),
                demoIncidents.size(),
                demoAlerts.size(),
                demoNotifications.size(),
                demoRules.size(),
                deletedServices,
                deletedHealthCheckRecords
        );
    }
}
