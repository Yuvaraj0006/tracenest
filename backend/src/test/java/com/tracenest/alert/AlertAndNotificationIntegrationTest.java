package com.tracenest.alert;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.tracenest.alert.dto.AlertRuleCreateRequest;
import com.tracenest.alert.dto.AlertRuleUpdateRequest;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.alert.model.NotificationEventType;
import com.tracenest.alert.service.AlertEvaluationService;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.IncidentEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.rca.model.IncidentStatus;
import com.tracenest.repository.*;
import com.tracenest.service.ServiceManagementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AlertAndNotificationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AlertRuleRepository alertRuleRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private ServiceManagementService serviceManagementService;

    @Autowired
    private ServiceHealthMonitoringService healthMonitoringService;

    @Autowired
    private AlertEvaluationService alertEvaluationService;

    private HttpServer mockServer;
    private String baseUrl;
    private final AtomicInteger healthResponseCode = new AtomicInteger(503);
    private volatile String healthPayload = "{\"status\":\"DOWN\"}";

    @BeforeEach
    void setUp() throws IOException {
        notificationRepository.deleteAll();
        alertRepository.deleteAll();
        alertRuleRepository.deleteAll();
        incidentRepository.deleteAll();
        anomalyRepository.deleteAll();
        traceRepository.deleteAll();
        serviceRepository.deleteAll();

        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockServer.setExecutor(Executors.newCachedThreadPool());
        mockServer.createContext("/health", exchange -> {
            byte[] bytes = healthPayload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(healthResponseCode.get(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockServer.start();
        baseUrl = "http://127.0.0.1:" + mockServer.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @Test
    @DisplayName("Rule CRUD supports create, validation of invalid thresholds, update, toggle, and delete")
    void ruleCrudAndValidation() throws Exception {
        AlertRuleCreateRequest validReq = new AlertRuleCreateRequest(
                "Orders High Error Rate",
                "Alert when HTTP error rate >= 15%",
                AlertConditionType.HIGH_ERROR_RATE,
                "orders-service",
                15.0,
                60,
                120,
                AlertSeverity.HIGH,
                true
        );

        String createResponse = mockMvc.perform(post("/v1/alerts/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ruleName").value("Orders High Error Rate"))
                .andExpect(jsonPath("$.thresholdValue").value(15.0))
                .andReturn().getResponse().getContentAsString();

        UUID ruleId = UUID.fromString(objectMapper.readTree(createResponse).get("id").asText());

        // Invalid threshold > 100% rejected cleanly
        AlertRuleCreateRequest invalidErrorPct = new AlertRuleCreateRequest(
                "Broken Percentage",
                "Should fail",
                AlertConditionType.HIGH_ERROR_RATE,
                null,
                150.0,
                60,
                60,
                AlertSeverity.MEDIUM,
                true
        );
        mockMvc.perform(post("/v1/alerts/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidErrorPct)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());

        // Invalid latency threshold <= 0 rejected cleanly
        AlertRuleCreateRequest invalidLatency = new AlertRuleCreateRequest(
                "Zero Latency",
                "Should fail",
                AlertConditionType.HIGH_REQUEST_LATENCY,
                null,
                0.0,
                60,
                60,
                AlertSeverity.LOW,
                true
        );
        mockMvc.perform(post("/v1/alerts/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidLatency)))
                .andExpect(status().isBadRequest());

        // Update & toggle
        AlertRuleUpdateRequest updateReq = new AlertRuleUpdateRequest(
                "Orders Critical Error Rate",
                "Updated threshold",
                AlertConditionType.HIGH_ERROR_RATE,
                "orders-service",
                25.0,
                30,
                60,
                AlertSeverity.CRITICAL,
                true
        );
        mockMvc.perform(put("/v1/alerts/rules/{id}", ruleId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruleName").value("Orders Critical Error Rate"))
                .andExpect(jsonPath("$.severity").value("CRITICAL"));

        mockMvc.perform(patch("/v1/alerts/rules/{id}/toggle", ruleId).param("enabled", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(delete("/v1/alerts/rules/{id}", ruleId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/v1/alerts/rules/{id}", ruleId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Full alert lifecycle: trigger from real health check, prevent duplicates on ACK, auto-resolve on recovery, and manage notifications")
    void fullHealthAlertLifecycleAndNotifications() throws Exception {
        // Register service (starts UNKNOWN) and create SERVICE_DOWN rule with 0s cooldown for lifecycle check
        var svc = serviceManagementService.registerService(new ServiceCreateRequest(
                "checkout-service", "Checkout API", "ACTIVE", baseUrl, baseUrl + "/health"
        ));

        AlertRuleCreateRequest ruleReq = new AlertRuleCreateRequest(
                "Checkout Availability",
                "Alert when checkout-service goes DOWN",
                AlertConditionType.SERVICE_DOWN,
                "checkout-service",
                1.0,
                10,
                0,
                AlertSeverity.CRITICAL,
                true
        );
        mockMvc.perform(post("/v1/alerts/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ruleReq)))
                .andExpect(status().isCreated());

        // Insufficient/UNKNOWN data before any check MUST NOT trigger false alerts
        var initialEval = alertEvaluationService.evaluateRules(true);
        assertThat(initialEval.alertsCreated()).isZero();
        assertThat(alertRepository.count()).isZero();

        // Execute real health check -> mock returns 503 DOWN
        healthMonitoringService.checkServiceHealth(svc.id());
        var triggeredEval = alertEvaluationService.evaluateRules(true);
        assertThat(triggeredEval.alertsCreated()).isEqualTo(1);
        assertThat(triggeredEval.notificationsCreated()).isEqualTo(1);

        // Repeat evaluation on ongoing DOWN state -> NO duplicate alert or duplicate notification!
        var duplicateEval = alertEvaluationService.evaluateRules(true);
        assertThat(duplicateEval.alertsCreated()).isZero();
        assertThat(duplicateEval.notificationsCreated()).isZero();
        assertThat(alertRepository.count()).isEqualTo(1);
        assertThat(notificationRepository.count()).isEqualTo(1);

        UUID alertId = alertRepository.findAll().get(0).getId();

        // Acknowledge alert via API
        mockMvc.perform(post("/v1/alerts/{id}/acknowledge", alertId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actor\":\"oncall-sre\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedBy").value("oncall-sre"));

        // Ongoing violation MUST NOT create a duplicate ACTIVE alert after acknowledgement
        alertEvaluationService.evaluateRules(true);
        assertThat(alertRepository.count()).isEqualTo(1);
        assertThat(alertRepository.findById(alertId).orElseThrow().getStatus()).isEqualTo(AlertStatus.ACKNOWLEDGED);

        // Verify unread notifications API and mark-read workflow
        mockMvc.perform(get("/v1/notifications/unread"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].alertId").value(alertId.toString()))
                .andExpect(jsonPath("$.content[0].read").value(false));

        UUID notifId = notificationRepository.findAll().get(0).getId();
        mockMvc.perform(patch("/v1/notifications/{id}/read", notifId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));

        // Simulate real service recovery -> UP
        healthResponseCode.set(200);
        healthPayload = "{\"status\":\"UP\"}";
        healthMonitoringService.checkServiceHealth(svc.id());

        var recoveryEval = alertEvaluationService.evaluateRules(true);
        assertThat(recoveryEval.alertsResolved()).isEqualTo(1);
        assertThat(recoveryEval.notificationsCreated()).isEqualTo(1);
        assertThat(alertRepository.findById(alertId).orElseThrow().getStatus()).isEqualTo(AlertStatus.RESOLVED);

        // Should have 2 notifications (ALERT_TRIGGERED [read] + ALERT_RESOLVED [unread])
        var allNotifs = notificationRepository.findAll();
        assertThat(allNotifs).hasSize(2);
        assertThat(allNotifs).anyMatch(n -> n.getEventType() == NotificationEventType.ALERT_RESOLVED && !n.isRead());

        // Mark all read and check alert summary endpoint
        mockMvc.perform(patch("/v1/notifications/read-all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        mockMvc.perform(get("/v1/alerts/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAlerts").value(1))
                .andExpect(jsonPath("$.resolvedAlerts").value(1))
                .andExpect(jsonPath("$.activeAlerts").value(0))
                .andExpect(jsonPath("$.unreadNotifications").value(0));
    }

    @Test
    @DisplayName("Evaluates trace error rate, request latency, degraded health, and critical anomaly rules from real records")
    void evaluatesTraceLatencyErrorRateDegradedAndAnomalyRules() throws Exception {
        Instant now = Instant.now();

        // Seed degraded service
        serviceRepository.save(ServiceEntity.builder()
                .serviceName("search-service")
                .serviceStatus("ACTIVE")
                .healthCheckUrl(baseUrl + "/health")
                .healthStatus(ServiceHealthStatus.DEGRADED)
                .lastHealthCheckAt(now)
                .healthResponseTimeMs(650L)
                .build());

        // Seed high-latency / high-error traces
        traceRepository.save(TraceEntity.builder()
                .traceId("t-alert-1").serviceName("search-service").endpoint("/search").httpMethod("GET")
                .statusCode(500).durationMs(900L).timestamp(now.minusSeconds(20)).build());
        traceRepository.save(TraceEntity.builder()
                .traceId("t-alert-2").serviceName("search-service").endpoint("/search").httpMethod("GET")
                .statusCode(200).durationMs(700L).timestamp(now.minusSeconds(10)).build());

        // Seed unresolved CRITICAL anomaly
        IncidentEntity openIncident = incidentRepository.save(IncidentEntity.builder()
                .incidentKey("search-incident-1")
                .status(IncidentStatus.OPEN)
                .primaryAnomalyId(UUID.randomUUID())
                .suspectedRootCause("Database timeout")
                .severity(AnomalySeverity.CRITICAL)
                .confidenceScore(88.0)
                .conclusive(true)
                .problemSummary("Database query latency spike affecting search-service")
                .rootCauseRationale("CRITICAL anomaly correlated with slow span queryIndex")
                .createdAt(now)
                .analysisTimestamp(now)
                .build());

        anomalyRepository.save(AnomalyEntity.builder()
                .serviceName("search-service")
                .operationName("queryIndex")
                .anomalyType(AnomalyType.LATENCY_SPIKE)
                .severity(AnomalySeverity.CRITICAL)
                .observedValue(900.0)
                .expectedBaseline(100.0)
                .metricUnit("ms")
                .detectedAt(now.minusSeconds(15))
                .lastSeenAt(now)
                .occurrenceCount(1)
                .deduplicationKey("anom-key-1")
                .explanation("Latency exceeded 8x baseline")
                .incidentId(openIncident.getId())
                .build());

        for (AlertRuleCreateRequest req : List.of(
                new AlertRuleCreateRequest("Degraded Rule", null, AlertConditionType.SERVICE_DEGRADED, null, 1.0, 30, 60, AlertSeverity.MEDIUM, true),
                new AlertRuleCreateRequest("Health Slow Rule", null, AlertConditionType.HIGH_SERVICE_RESPONSE_TIME, null, 500.0, 30, 60, AlertSeverity.HIGH, true),
                new AlertRuleCreateRequest("Trace Error Rule", null, AlertConditionType.HIGH_ERROR_RATE, null, 25.0, 30, 60, AlertSeverity.HIGH, true),
                new AlertRuleCreateRequest("Trace Latency Rule", null, AlertConditionType.HIGH_REQUEST_LATENCY, null, 500.0, 30, 60, AlertSeverity.HIGH, true),
                new AlertRuleCreateRequest("Critical Anomaly Rule", null, AlertConditionType.CRITICAL_ANOMALY, null, 1.0, 30, 60, AlertSeverity.CRITICAL, true)
        )) {
            mockMvc.perform(post("/v1/alerts/rules")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated());
        }

        var result = alertEvaluationService.evaluateRules(true);
        assertThat(result.rulesEvaluated()).isEqualTo(5);
        assertThat(result.alertsCreated()).isEqualTo(5);
        assertThat(result.notificationsCreated()).isEqualTo(5);

        // Verify GET /v1/alerts filtering and manual resolve
        mockMvc.perform(get("/v1/alerts").param("severity", "CRITICAL").param("serviceName", "search-service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].conditionType").value("CRITICAL_ANOMALY"));

        UUID anyAlertId = alertRepository.findAll().get(0).getId();
        mockMvc.perform(post("/v1/alerts/{id}/resolve", anyAlertId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Mitigated manually\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolutionNote").value("Mitigated manually"));
    }
}
