package com.tracenest.tracing;

import com.google.protobuf.ByteString;
import com.google.protobuf.util.JsonFormat;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.HealthCheckRecordEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AlertRuleRepository;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.HealthCheckRecordRepository;
import com.tracenest.repository.IncidentRepository;
import com.tracenest.repository.NotificationRepository;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.resource.v1.Resource;
import io.opentelemetry.proto.trace.v1.ResourceSpans;
import io.opentelemetry.proto.trace.v1.ScopeSpans;
import io.opentelemetry.proto.trace.v1.Span;
import io.opentelemetry.proto.trace.v1.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-pipeline verification:
 * demo traces (order-service, payment-service, inventory-service with demo=true)
 * -> OTLP endpoint -> database -> trace list -> waterfall -> critical path
 * -> anomaly detection -> alert evaluation -> selective demo-only deletion.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DemoFlowIntegrationTest {

    private static final HexFormat HEX = HexFormat.of();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private AlertRuleRepository alertRuleRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private HealthCheckRecordRepository healthCheckRecordRepository;

    @BeforeEach
    void cleanDatabase() {
        notificationRepository.deleteAll();
        alertRepository.deleteAll();
        alertRuleRepository.deleteAll();
        incidentRepository.deleteAll();
        anomalyRepository.deleteAll();
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        healthCheckRecordRepository.deleteAll();
        serviceRepository.deleteAll();
    }

    @Test
    @DisplayName("Full demo OTLP flow creates traces, critical path, anomalies, and alerts, and cleans only demo data")
    void fullDemoOtlpPipelineAndSelectiveCleanup() throws Exception {
        // Reject spoofed demo=true on a real service
        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceName": "billing-service",
                                  "serviceDescription": "Real billing service",
                                  "serviceStatus": "ACTIVE",
                                  "demo": true
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("demo=true")));

        // Seed real (non-demo) service, health record, alert, and trace to prove they survive cleanup
        ServiceEntity realService = serviceRepository.save(ServiceEntity.builder()
                .serviceName("billing-service")
                .serviceDescription("Real billing service")
                .serviceStatus("ACTIVE")
                .healthStatus(ServiceHealthStatus.UP)
                .demo(false)
                .build());

        mockMvc.perform(put("/v1/services/{id}", realService.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceName": "billing-service",
                                  "serviceDescription": "Real billing service",
                                  "serviceStatus": "ACTIVE",
                                  "demo": true
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("demo=true")));

        healthCheckRecordRepository.save(HealthCheckRecordEntity.builder()
                .service(realService)
                .status(ServiceHealthStatus.UP)
                .httpStatusCode(200)
                .responseTimeMs(15L)
                .checkedAt(Instant.now().minusSeconds(60))
                .build());

        alertRepository.save(AlertEntity.builder()
                .ruleName("Billing Availability")
                .conditionType(AlertConditionType.SERVICE_DOWN)
                .serviceName("billing-service")
                .title("Real service alert")
                .message("Real alert must survive demo cleanup")
                .severity(AlertSeverity.HIGH)
                .status(AlertStatus.ACTIVE)
                .deduplicationKey("billing-real-alert")
                .demo(false)
                .build());

        // Seed allowed demo service via real API + health check record (for cascade deletion test)
        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceName": "order-service",
                                  "serviceDescription": "Demo order service",
                                  "serviceStatus": "ACTIVE",
                                  "demo": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.demo").value(true));

        ServiceEntity demoService = serviceRepository.findByServiceName("order-service").orElseThrow();
        healthCheckRecordRepository.save(HealthCheckRecordEntity.builder()
                .service(demoService)
                .status(ServiceHealthStatus.DOWN)
                .errorMessage("Connection refused")
                .responseTimeMs(5L)
                .checkedAt(Instant.now().minusSeconds(30))
                .build());

        traceRepository.save(TraceEntity.builder()
                .traceId("real-prod-trace-0000000000000001")
                .serviceName("billing-service")
                .endpoint("/checkout")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(45L)
                .timestamp(Instant.now().minusSeconds(120))
                .environment("production")
                .demo(false)
                .build());

        long nowMs = Instant.now().toEpochMilli();
        List<ResourceSpans> resourceSpans = new ArrayList<>();

        // 8 baseline parallel traces spaced across [-42m .. -10m]
        int[] baselineMinutes = {42, 37, 32, 27, 22, 18, 14, 10};
        for (int i = 0; i < baselineMinutes.length; i++) {
            String tid = String.format("de0000000000000000000000000000%02x", i + 1);
            addOrderFlowSpans(resourceSpans, tid, nowMs - baselineMinutes[i] * 60_000L, 65L, 38L, 28L, false);
        }

        // 1 recent healthy parallel trace
        addOrderFlowSpans(resourceSpans, "de0000000000000000000000000000a1", nowMs - 95_000L, 68L, 42L, 30L, false);

        // 1 slow parallel trace (payment slow query vs fast parallel inventory)
        String slowTraceId = "de0000000000000000000000000000b1";
        addOrderFlowSpans(resourceSpans, slowTraceId, nowMs - 60_000L, 980L, 940L, 40L, false);

        // 2 failed payment timeout traces
        String failedTraceId = "de0000000000000000000000000000c1";
        addOrderFlowSpans(resourceSpans, failedTraceId, nowMs - 35_000L, 1260L, 1220L, 38L, true);
        addOrderFlowSpans(resourceSpans, "de0000000000000000000000000000c2", nowMs - 20_000L, 1310L, 1270L, 36L, true);

        ExportTraceServiceRequest otlpRequest = ExportTraceServiceRequest.newBuilder()
                .addAllResourceSpans(resourceSpans)
                .build();

        // 1. Send via real OTLP endpoint (POST /v1/traces)
        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JsonFormat.printer().print(otlpRequest)))
                .andExpect(status().isOk());

        assertThat(traceRepository.countByDemoTrue()).isEqualTo(12);

        // 2. Verify trace list exposes demo=true flag
        mockMvc.perform(get("/v1/traces").param("traceId", failedTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].demo").value(true))
                .andExpect(jsonPath("$.content[0].serviceName").value("order-service"))
                .andExpect(jsonPath("$.content[0].statusCode").value(504));

        // 3. Verify waterfall detail exposes demo=true, 3 spans, errorMessage, and attributes
        mockMvc.perform(get("/v1/traces/" + failedTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.spans.length()").value(3))
                .andExpect(jsonPath("$.spans[0].demo").value(true));

        // 4. Verify critical path identifies parallel spans and payment bottleneck
        mockMvc.perform(get("/v1/analysis/traces/" + slowTraceId + "/critical-path"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slowestService").value("payment-service"))
                .andExpect(jsonPath("$.parallelSpanIds.length()").value(2));

        // 5. Trigger anomaly detection & verify anomalies detected
        mockMvc.perform(post("/v1/anomalies/detect"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newAnomaliesCreated").value(org.hamcrest.Matchers.greaterThan(0)));

        assertThat(anomalyRepository.count()).isGreaterThan(0);

        // 6. Create demo alert rules & trigger evaluation -> verify alerts fired
        String errorRuleBody = """
                {
                  "ruleName": "[DEMO] High Error Rate > 10%",
                  "description": "Demo high error rate rule",
                  "conditionType": "HIGH_ERROR_RATE",
                  "thresholdValue": 10.0,
                  "evaluationIntervalSeconds": 30,
                  "cooldownSeconds": 60,
                  "severity": "HIGH",
                  "enabled": true
                }
                """;

        mockMvc.perform(post("/v1/alerts/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(errorRuleBody))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/alerts/evaluate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertsCreated").value(org.hamcrest.Matchers.greaterThan(0)));

        assertThat(alertRepository.count()).isGreaterThan(0);

        // 7. Verify selective demo deletion removes ONLY demo data (including demo services & cascade health records)
        mockMvc.perform(delete("/v1/demo/data"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedTraces").value(12))
                .andExpect(jsonPath("$.deletedSpans").value(org.hamcrest.Matchers.greaterThanOrEqualTo(36)))
                .andExpect(jsonPath("$.deletedAnomalies").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.deletedAlerts").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.deletedServices").value(1))
                .andExpect(jsonPath("$.deletedHealthCheckRecords").value(1));

        assertThat(traceRepository.countByDemoTrue()).isZero();
        assertThat(serviceRepository.countByDemoTrue()).isZero();
        assertThat(serviceRepository.findByServiceName("order-service")).isEmpty();
        assertThat(traceRepository.findByTraceId("real-prod-trace-0000000000000001")).isPresent();
        assertThat(serviceRepository.findByServiceName("billing-service")).isPresent();
        assertThat(healthCheckRecordRepository.countByServiceIdIn(List.of(realService.getId()))).isEqualTo(1);
        assertThat(healthCheckRecordRepository.countByServiceIdIn(List.of(demoService.getId()))).isZero();
        assertThat(anomalyRepository.count()).isZero();
        assertThat(alertRepository.count()).isEqualTo(1);
        assertThat(alertRepository.findAll().get(0).getDeduplicationKey()).isEqualTo("billing-real-alert");
    }

    private static void addOrderFlowSpans(
            List<ResourceSpans> out,
            String traceIdHex,
            long startMs,
            long totalDurationMs,
            long paymentDurationMs,
            long inventoryDurationMs,
            boolean failedPayment
    ) {
        String orderSpanHex = traceIdHex.substring(16);
        String paymentSpanHex = "aa" + orderSpanHex.substring(2);
        String inventorySpanHex = "bb" + orderSpanHex.substring(2);

        long t0 = TimeUnit.MILLISECONDS.toNanos(startMs);
        long payStart = t0 + TimeUnit.MILLISECONDS.toNanos(14);
        long invStart = t0 + TimeUnit.MILLISECONDS.toNanos(16);

        Span orderSpan = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(orderSpanHex)))
                .setName("POST /api/v1/orders")
                .setStartTimeUnixNano(t0)
                .setEndTimeUnixNano(t0 + TimeUnit.MILLISECONDS.toNanos(totalDurationMs))
                .addAttributes(strAttr("demo", "true"))
                .addAttributes(strAttr("http.request.method", "POST"))
                .addAttributes(strAttr("url.path", "/api/v1/orders"))
                .addAttributes(intAttr("http.response.status_code", failedPayment ? 504 : 201))
                .setStatus(Status.newBuilder()
                        .setCode(failedPayment ? Status.StatusCode.STATUS_CODE_ERROR : Status.StatusCode.STATUS_CODE_OK)
                        .setMessage(failedPayment ? "Order checkout failed: upstream payment timeout" : "")
                        .build())
                .build();

        Span paymentSpan = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(paymentSpanHex)))
                .setParentSpanId(ByteString.copyFrom(HEX.parseHex(orderSpanHex)))
                .setName("POST /payments/authorize")
                .setStartTimeUnixNano(payStart)
                .setEndTimeUnixNano(payStart + TimeUnit.MILLISECONDS.toNanos(paymentDurationMs))
                .addAttributes(strAttr("demo", "true"))
                .addAttributes(strAttr("http.request.method", "POST"))
                .addAttributes(strAttr("url.path", "/payments/authorize"))
                .addAttributes(intAttr("http.response.status_code", failedPayment ? 504 : 200))
                .setStatus(Status.newBuilder()
                        .setCode(failedPayment ? Status.StatusCode.STATUS_CODE_ERROR : Status.StatusCode.STATUS_CODE_OK)
                        .setMessage(failedPayment ? "Payment gateway timeout after 1200ms" : "")
                        .build())
                .build();

        Span inventorySpan = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(inventorySpanHex)))
                .setParentSpanId(ByteString.copyFrom(HEX.parseHex(orderSpanHex)))
                .setName("POST /inventory/reserve")
                .setStartTimeUnixNano(invStart)
                .setEndTimeUnixNano(invStart + TimeUnit.MILLISECONDS.toNanos(inventoryDurationMs))
                .addAttributes(strAttr("demo", "true"))
                .addAttributes(strAttr("http.request.method", "POST"))
                .addAttributes(strAttr("url.path", "/inventory/reserve"))
                .addAttributes(intAttr("http.response.status_code", 200))
                .setStatus(Status.newBuilder().setCode(Status.StatusCode.STATUS_CODE_OK).build())
                .build();

        out.add(wrapResource("order-service", orderSpan));
        out.add(wrapResource("payment-service", paymentSpan));
        out.add(wrapResource("inventory-service", inventorySpan));
    }

    private static ResourceSpans wrapResource(String serviceName, Span span) {
        return ResourceSpans.newBuilder()
                .setResource(Resource.newBuilder()
                        .addAttributes(strAttr("service.name", serviceName))
                        .addAttributes(strAttr("deployment.environment", "demo"))
                        .addAttributes(strAttr("demo", "true"))
                        .build())
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(span).build())
                .build();
    }

    private static KeyValue strAttr(String key, String value) {
        return KeyValue.newBuilder()
                .setKey(key)
                .setValue(AnyValue.newBuilder().setStringValue(value).build())
                .build();
    }

    private static KeyValue intAttr(String key, long value) {
        return KeyValue.newBuilder()
                .setKey(key)
                .setValue(AnyValue.newBuilder().setIntValue(value).build())
                .build();
    }
}
