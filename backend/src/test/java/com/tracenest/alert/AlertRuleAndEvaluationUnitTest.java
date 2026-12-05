package com.tracenest.alert;

import com.tracenest.alert.dto.AlertEvaluationResultResponse;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.alert.model.AlertingProperties;
import com.tracenest.alert.scheduler.AlertEvaluationScheduler;
import com.tracenest.alert.service.AlertEvaluationService;
import com.tracenest.alert.service.NotificationService;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.AlertRuleEntity;
import com.tracenest.health.dto.ServiceHealthResponse;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.repository.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AlertRuleAndEvaluationUnitTest {

    @Mock
    private AlertRuleRepository alertRuleRepository;
    @Mock
    private AlertRepository alertRepository;
    @Mock
    private AnomalyRepository anomalyRepository;
    @Mock
    private IncidentRepository incidentRepository;
    @Mock
    private TraceRepository traceRepository;
    @Mock
    private ServiceHealthMonitoringService healthMonitoringService;
    @Mock
    private NotificationService notificationService;

    @Test
    @DisplayName("Respects evaluation interval and cooldown period after recent resolved alert")
    void respectsIntervalAndCooldown() {
        AlertingProperties props = new AlertingProperties();
        AlertEvaluationService service = new AlertEvaluationService(
                alertRuleRepository,
                alertRepository,
                anomalyRepository,
                incidentRepository,
                traceRepository,
                healthMonitoringService,
                notificationService,
                props
        );

        UUID ruleId = UUID.randomUUID();
        AlertRuleEntity rule = AlertRuleEntity.builder()
                .id(ruleId)
                .ruleName("Down Rule")
                .conditionType(AlertConditionType.SERVICE_DOWN)
                .targetServiceName("auth-service")
                .thresholdValue(1.0)
                .evaluationIntervalSeconds(60)
                .cooldownSeconds(300)
                .severity(AlertSeverity.CRITICAL)
                .enabled(true)
                .lastEvaluatedAt(Instant.now().minusSeconds(10)) // interval not elapsed yet
                .build();

        when(alertRuleRepository.findByEnabledTrue()).thenReturn(List.of(rule));

        // 1. Interval not elapsed -> 0 rules evaluated
        AlertEvaluationResultResponse skippedInterval = service.evaluateRules(false);
        assertThat(skippedInterval.rulesEvaluated()).isZero();
        verifyNoInteractions(alertRepository);

        // 2. Force evaluate, but cooldown is active on recently resolved alert -> suppressed cleanly
        when(healthMonitoringService.getAllServiceHealth()).thenReturn(List.of(
                new ServiceHealthResponse(
                        UUID.randomUUID(), "auth-service", "ACTIVE", null, null, null,
                        ServiceHealthStatus.DOWN, Instant.now(), 20L, null, "Connection refused"
                )
        ));
        when(traceRepository.aggregateServiceTraceStatsSince(any())).thenReturn(List.of());
        when(incidentRepository.findAll()).thenReturn(List.of());
        when(anomalyRepository.findByDetectedAtBetweenOrderByDetectedAtAsc(any(), any())).thenReturn(List.of());
        String dedupKey = ruleId + "::SERVICE_DOWN::auth-service";
        when(alertRepository.findByRuleIdAndStatusIn(eq(ruleId), any())).thenReturn(List.of());
        when(alertRepository.findByRuleIdAndStatusOrderByResolvedAtDesc(eq(ruleId), eq(AlertStatus.RESOLVED)))
                .thenReturn(List.of(AlertEntity.builder()
                        .id(UUID.randomUUID())
                        .deduplicationKey(dedupKey)
                        .status(AlertStatus.RESOLVED)
                        .resolvedAt(Instant.now().minusSeconds(30))
                        .build()));

        AlertEvaluationResultResponse suppressed = service.evaluateRules(true);
        assertThat(suppressed.rulesEvaluated()).isEqualTo(1);
        assertThat(suppressed.alertsCreated()).isZero();
        verify(alertRepository, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("Scheduled job invokes evaluateRules(false) only when enabled")
    void scheduledJobDelegatesWhenEnabled() {
        AlertEvaluationService mockEval = mock(AlertEvaluationService.class);
        AlertingProperties props = new AlertingProperties();
        props.getScheduler().setEnabled(false);

        AlertEvaluationScheduler scheduler = new AlertEvaluationScheduler(mockEval, props);
        scheduler.evaluateDueAlertRules();
        verifyNoInteractions(mockEval);

        props.getScheduler().setEnabled(true);
        when(mockEval.evaluateRules(false))
                .thenReturn(new AlertEvaluationResultResponse(1, 0, 0, 0, 0, false, Instant.now()));
        scheduler.evaluateDueAlertRules();
        verify(mockEval).evaluateRules(false);
    }

    @Test
    @DisplayName("Excludes offline demo services from global SERVICE_DOWN rules while keeping real services alerting")
    void excludesDemoServicesFromGlobalHealthAlertsByDefault() {
        AlertingProperties props = new AlertingProperties();
        props.getEvaluation().setIncludeDemoServices(false);
        AlertEvaluationService service = new AlertEvaluationService(
                alertRuleRepository,
                alertRepository,
                anomalyRepository,
                incidentRepository,
                traceRepository,
                healthMonitoringService,
                notificationService,
                props
        );

        UUID ruleId = UUID.randomUUID();
        AlertRuleEntity globalDownRule = AlertRuleEntity.builder()
                .id(ruleId)
                .ruleName("Global Service Unavailable")
                .conditionType(AlertConditionType.SERVICE_DOWN)
                .targetServiceName(null)
                .thresholdValue(1.0)
                .evaluationIntervalSeconds(60)
                .cooldownSeconds(300)
                .severity(AlertSeverity.CRITICAL)
                .enabled(true)
                .build();

        when(alertRuleRepository.findByEnabledTrue()).thenReturn(List.of(globalDownRule));
        when(healthMonitoringService.getAllServiceHealth()).thenReturn(List.of(
                new ServiceHealthResponse(
                        UUID.randomUUID(), "order-service", "ACTIVE", null, null, null,
                        ServiceHealthStatus.DOWN, Instant.now(), 5L, null, "Connection refused", true
                ),
                new ServiceHealthResponse(
                        UUID.randomUUID(), "checkout-prod", "ACTIVE", null, null, null,
                        ServiceHealthStatus.DOWN, Instant.now(), 25L, null, "HTTP 503", false
                )
        ));
        when(traceRepository.aggregateServiceTraceStatsSince(any())).thenReturn(List.of());
        when(incidentRepository.findAll()).thenReturn(List.of());
        when(anomalyRepository.findByDetectedAtBetweenOrderByDetectedAtAsc(any(), any())).thenReturn(List.of());
        when(alertRepository.findByRuleIdAndStatusIn(eq(ruleId), any())).thenReturn(List.of());
        when(alertRepository.findByRuleIdAndStatusOrderByResolvedAtDesc(eq(ruleId), eq(AlertStatus.RESOLVED)))
                .thenReturn(List.of());
        when(alertRepository.save(any(AlertEntity.class))).thenAnswer(inv -> {
            AlertEntity saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        AlertEvaluationResultResponse result = service.evaluateRules(true);

        assertThat(result.alertsCreated()).isEqualTo(1);
        org.mockito.ArgumentCaptor<AlertEntity> captor = org.mockito.ArgumentCaptor.forClass(AlertEntity.class);
        verify(alertRepository, times(1)).save(captor.capture());
        AlertEntity triggered = captor.getValue();
        assertThat(triggered.getServiceName()).isEqualTo("checkout-prod");
        assertThat(triggered.isDemo()).isFalse();
    }
}
