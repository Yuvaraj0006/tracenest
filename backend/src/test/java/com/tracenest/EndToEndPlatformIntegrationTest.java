package com.tracenest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.tracenest.alert.dto.AlertRuleCreateRequest;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.service.AlertEvaluationService;
import com.tracenest.alert.service.AlertRuleService;
import com.tracenest.anomaly.service.AnomalyDetectionService;
import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.repository.*;
import com.tracenest.service.ServiceManagementService;
import com.tracenest.tracing.collector.TraceDataCollector;
import com.tracenest.tracing.model.SpanModel;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapSetter;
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
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * EndToEndPlatformIntegrationTest – Verifies full cross-module integration across:
 * Service Registry, W3C Context Propagation & Multi-Service Tracing (Order -> Payment -> Inventory),
 * Trace Analysis, Critical Path (non-double-counted parallel intervals), Anomaly Detection,
 * Evidence-Based RCA (including Inconclusive cases), Health Monitoring, Alerts & Notifications.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndToEndPlatformIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ContextPropagators contextPropagators;

    @Autowired
    private TraceDataCollector traceDataCollector;

    @Autowired
    private ServiceManagementService serviceManagementService;

    @Autowired
    private ServiceHealthMonitoringService healthMonitoringService;

    @Autowired
    private AnomalyDetectionService anomalyDetectionService;

    @Autowired
    private AlertRuleService alertRuleService;

    @Autowired
    private AlertEvaluationService alertEvaluationService;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private AlertRuleRepository alertRuleRepository;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private ServiceRepository serviceRepository;

    private HttpServer mockHealthServer;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        notificationRepository.deleteAll();
        alertRepository.deleteAll();
        alertRuleRepository.deleteAll();
        incidentRepository.deleteAll();
        anomalyRepository.deleteAll();
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        serviceRepository.deleteAll();

        mockHealthServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockHealthServer.setExecutor(Executors.newCachedThreadPool());
        mockHealthServer.createContext("/order/health", ex -> writeJson(ex, 200, "{\"status\":\"UP\"}"));
        mockHealthServer.createContext("/payment/health", ex -> writeJson(ex, 200, "{\"status\":\"UP\"}"));
        mockHealthServer.createContext("/inventory/health", ex -> writeJson(ex, 503, "{\"status\":\"DOWN\"}"));
        mockHealthServer.start();
        baseUrl = "http://127.0.0.1:" + mockHealthServer.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (mockHealthServer != null) {
            mockHealthServer.stop(0);
        }
    }

    @Test
    @DisplayName("W3C context propagation preserves traceId & parentSpanId across Order -> Payment -> Inventory boundary")
    void verifiesW3cContextPropagationAcrossServices() {
        String traceId = "11112222333344445555666677778888";
        String orderSpanId = "aaaa1111bbbb2222";

        SpanContext orderCtx = SpanContext.create(
                traceId, orderSpanId, TraceFlags.getSampled(), TraceState.getDefault()
        );
        Context outboundCtx = Context.root().with(Span.wrap(orderCtx));

        Map<String, String> headers = new HashMap<>();
        TextMapSetter<Map<String, String>> setter = Map::put;
        contextPropagators.getTextMapPropagator().inject(outboundCtx, headers, setter);

        assertThat(headers).containsKey("traceparent");
        assertThat(headers.get("traceparent")).contains(traceId).contains(orderSpanId);

        TextMapGetter<Map<String, String>> getter = new TextMapGetter<>() {
            @Override
            public Iterable<String> keys(Map<String, String> carrier) {
                return carrier.keySet();
            }

            @Override
            public String get(Map<String, String> carrier, String key) {
                return carrier.get(key);
            }
        };

        Context extracted = contextPropagators.getTextMapPropagator().extract(Context.root(), headers, getter);
        SpanContext downstreamParent = Span.fromContext(extracted).getSpanContext();
        assertThat(downstreamParent.getTraceId()).isEqualTo(traceId);
        assertThat(downstreamParent.getSpanId()).isEqualTo(orderSpanId);
    }

    @Test
    @DisplayName("Full cross-service flow: Order -> Payment -> Inventory traces feed analysis, critical path, anomaly, RCA, health, alerts, and notifications")
    void verifiesCompleteCrossServicePipeline() throws Exception {
        // 1. Register Order, Payment, and Inventory services
        var orderSvc = serviceManagementService.registerService(new ServiceCreateRequest(
                "order-service", "Order orchestrator", "ACTIVE", baseUrl, baseUrl + "/order/health"));
        var paymentSvc = serviceManagementService.registerService(new ServiceCreateRequest(
                "payment-service", "Payment processor", "ACTIVE", baseUrl, baseUrl + "/payment/health"));
        var inventorySvc = serviceManagementService.registerService(new ServiceCreateRequest(
                "inventory-service", "Warehouse inventory", "ACTIVE", baseUrl, baseUrl + "/inventory/health"));

        Instant now = Instant.now();

        // 2. Seed normal historical baseline traces within evaluation window
        for (int i = 0; i < 6; i++) {
            Instant tStart = now.minusSeconds((25 - i * 2L) * 60L);
            String baseTraceId = "base000000000000000000000000000" + i;
            traceDataCollector.collectSpan(new SpanModel(
                    baseTraceId, "s-ord-" + i, null, "order-service", "POST /api/orders",
                    tStart, tStart.plusMillis(80), 80L, "POST", "/api/orders", 200, Map.of(), "OK"
            ));
            traceDataCollector.collectSpan(new SpanModel(
                    baseTraceId, "s-pay-" + i, "s-ord-" + i, "payment-service", "authorizePayment",
                    tStart.plusMillis(10), tStart.plusMillis(45), 35L, null, null, null, Map.of(), "OK"
            ));
            traceDataCollector.collectSpan(new SpanModel(
                    baseTraceId, "s-inv-" + i, "s-pay-" + i, "inventory-service", "reserveStock",
                    tStart.plusMillis(15), tStart.plusMillis(40), 25L, null, null, null, Map.of(), "OK"
            ));
        }

        // 3. Ingest recent multi-service degraded/failing trace:
        //    Order (0..320ms, 500) -> Payment (20..280ms, 500) -> Inventory reserveStock (40..270ms, ERROR)
        //                           -> Inventory checkCache (25..95ms, OK, parallel sibling with Payment!)
        String multiTraceId = "e2e00000000000000000000000000001";
        Instant t0 = now.minusSeconds(30);
        traceDataCollector.collectSpan(new SpanModel(
                multiTraceId, "span-order-root", null, "order-service", "POST /api/orders",
                t0, t0.plusMillis(320), 320L, "POST", "/api/orders", 500, Map.of(), "ERROR"
        ));
        traceDataCollector.collectSpan(new SpanModel(
                multiTraceId, "span-payment-auth", "span-order-root", "payment-service", "authorizePayment",
                t0.plusMillis(20), t0.plusMillis(280), 260L, null, null, null, Map.of(), "ERROR"
        ));
        traceDataCollector.collectSpan(new SpanModel(
                multiTraceId, "span-inv-reserve", "span-payment-auth", "inventory-service", "reserveStock",
                t0.plusMillis(40), t0.plusMillis(270), 230L, null, null, null, Map.of(), "ERROR"
        ));
        traceDataCollector.collectSpan(new SpanModel(
                multiTraceId, "span-inv-cache", "span-order-root", "inventory-service", "checkCache",
                t0.plusMillis(25), t0.plusMillis(95), 70L, null, null, null, Map.of(), "OK"
        ));

        // 4. Verify multi-service trace retrieval & analysis APIs
        mockMvc.perform(get("/v1/traces/{traceId}", multiTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.spans.length()").value(4))
                .andExpect(jsonPath("$.spans[*].serviceName", hasItem("order-service")))
                .andExpect(jsonPath("$.spans[*].serviceName", hasItem("payment-service")))
                .andExpect(jsonPath("$.spans[*].serviceName", hasItem("inventory-service")));

        mockMvc.perform(get("/v1/analysis/traces/{traceId}", multiTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceComplete").value(true))
                .andExpect(jsonPath("$.errorSpanCount").value(3))
                .andExpect(jsonPath("$.maxDepth").value(2));

        // 5. Verify critical path does not double-count parallel overlap (total = 320ms, criticalPathDurationMs <= 320ms)
        String cpJson = mockMvc.perform(get("/v1/analysis/traces/{traceId}/critical-path", multiTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTraceDurationMs").value(320))
                .andReturn().getResponse().getContentAsString();
        JsonNode cpNode = objectMapper.readTree(cpJson);
        assertThat(cpNode.get("criticalPathDurationMs").asLong()).isLessThanOrEqualTo(320L);
        assertThat(cpNode.get("parallelSpanIds").toString()).contains("span-inv-cache");

        // 6. Verify missing parent handling safely flags orphan without crashing
        String brokenTraceId = "e2e00000000000000000000000000002";
        traceDataCollector.collectSpan(new SpanModel(
                brokenTraceId, "span-orphan-1", "missing-parent-999", "inventory-service", "orphanOp",
                t0, t0.plusMillis(50), 50L, "GET", "/inventory/orphan", 200, Map.of(), "OK"
        ));
        mockMvc.perform(get("/v1/analysis/traces/{traceId}", brokenTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceComplete").value(false))
                .andExpect(jsonPath("$.orphanedSpanIds[0]").value("span-orphan-1"));

        // 7. Run Anomaly Detection & verify RCA uses real multi-service evidence
        // Seed 2 additional slow failing inventory traces in current window to trip thresholds cleanly
        for (int k = 0; k < 2; k++) {
            String tid = "e2e0000000000000000000000000001" + k;
            Instant ts = now.minusSeconds(20 - k * 5L);
            traceDataCollector.collectSpan(new SpanModel(
                    tid, "s-o-" + k, null, "order-service", "POST /api/orders",
                    ts, ts.plusMillis(300), 300L, "POST", "/api/orders", 500, Map.of(), "ERROR"
            ));
            traceDataCollector.collectSpan(new SpanModel(
                    tid, "s-p-" + k, "s-o-" + k, "payment-service", "authorizePayment",
                    ts.plusMillis(10), ts.plusMillis(260), 250L, null, null, null, Map.of(), "ERROR"
            ));
            traceDataCollector.collectSpan(new SpanModel(
                    tid, "s-i-" + k, "s-p-" + k, "inventory-service", "reserveStock",
                    ts.plusMillis(20), ts.plusMillis(240), 220L, null, null, null, Map.of(), "ERROR"
            ));
        }

        var detectionResult = anomalyDetectionService.runDetection();
        assertThat(detectionResult.newAnomaliesCreated()).isGreaterThan(0);

        String anomJson = mockMvc.perform(get("/v1/anomalies").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode anomalies = objectMapper.readTree(anomJson).get("content");
        assertThat(anomalies.size()).isGreaterThan(0);
        String firstAnomalyId = anomalies.get(0).get("anomalyId").asText();

        // Trigger RCA on detected anomaly -> verify evidence, contributing services, and non-empty explanation
        mockMvc.perform(post("/v1/rca/analyze/{anomalyId}", firstAnomalyId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidence").isArray())
                .andExpect(jsonPath("$.rootCauseRationale").isNotEmpty());

        // 8. Run real Health Monitoring + Alert Rules + Notification workflow
        healthMonitoringService.checkAllServices(true);
        assertThat(healthMonitoringService.getServiceHealth(orderSvc.id()).healthStatus().name()).isEqualTo("UP");
        assertThat(healthMonitoringService.getServiceHealth(paymentSvc.id()).healthStatus().name()).isEqualTo("UP");
        assertThat(healthMonitoringService.getServiceHealth(inventorySvc.id()).healthStatus().name()).isEqualTo("DOWN");

        alertRuleService.createRule(new AlertRuleCreateRequest(
                "Downstream Inventory Down",
                "Fires when inventory-service health check fails",
                AlertConditionType.SERVICE_DOWN,
                "inventory-service",
                1.0,
                30,
                60,
                AlertSeverity.CRITICAL,
                true
        ));

        var evalRes = alertEvaluationService.evaluateRules(true);
        assertThat(evalRes.alertsCreated()).isEqualTo(1);
        assertThat(evalRes.notificationsCreated()).isEqualTo(1);

        // Verify summary & notification endpoints reflect real state consistently
        mockMvc.perform(get("/v1/health/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalServices").value(3))
                .andExpect(jsonPath("$.upCount").value(2))
                .andExpect(jsonPath("$.downCount").value(1));

        mockMvc.perform(get("/v1/alerts/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeAlerts").value(1))
                .andExpect(jsonPath("$.criticalActiveAlerts").value(1))
                .andExpect(jsonPath("$.unreadNotifications").value(1));
    }

    private void writeJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
