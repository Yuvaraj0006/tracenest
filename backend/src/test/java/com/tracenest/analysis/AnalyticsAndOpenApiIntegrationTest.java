package com.tracenest.analysis;

import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.entity.AlertEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.AlertRepository;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalyticsAndOpenApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @BeforeEach
    void setUp() {
        alertRepository.deleteAll();
        anomalyRepository.deleteAll();
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        serviceRepository.deleteAll();
    }

    @Test
    @DisplayName("OpenAPI v3 spec and Swagger UI endpoints are reachable")
    void swaggerUiAndOpenApiDocsReachable() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.info.title").value("TraceNest Observability & Intelligent Debugging API"));

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /v1/analytics/summary and /latency return real aggregated metrics")
    void analyticsSummaryAndLatencyEndpointsWork() throws Exception {
        serviceRepository.save(ServiceEntity.builder()
                .serviceName("order-service")
                .serviceStatus("ACTIVE")
                .healthStatus(ServiceHealthStatus.UP)
                .build());
        serviceRepository.save(ServiceEntity.builder()
                .serviceName("payment-service")
                .serviceStatus("ACTIVE")
                .healthStatus(ServiceHealthStatus.DEGRADED)
                .build());

        Instant now = Instant.now();
        traceRepository.save(TraceEntity.builder()
                .traceId("t-ok-1")
                .serviceName("order-service")
                .endpoint("/orders")
                .httpMethod("POST")
                .statusCode(201)
                .durationMs(100L)
                .timestamp(now.minusSeconds(30))
                .environment("production")
                .build());
        traceRepository.save(TraceEntity.builder()
                .traceId("t-err-1")
                .serviceName("payment-service")
                .endpoint("/charge")
                .httpMethod("POST")
                .statusCode(502)
                .durationMs(500L)
                .timestamp(now.minusSeconds(10))
                .environment("staging")
                .build());

        alertRepository.save(AlertEntity.builder()
                .ruleName("Payment 5xx")
                .conditionType(AlertConditionType.HIGH_ERROR_RATE)
                .serviceName("payment-service")
                .title("High Error Rate")
                .message("Payment error rate exceeded threshold")
                .severity(AlertSeverity.HIGH)
                .status(AlertStatus.ACTIVE)
                .deduplicationKey("pay-err")
                .occurrenceCount(1)
                .createdAt(now)
                .updatedAt(now)
                .lastTriggeredAt(now)
                .build());

        mockMvc.perform(get("/v1/analytics/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(2))
                .andExpect(jsonPath("$.successfulRequests").value(1))
                .andExpect(jsonPath("$.failedRequests").value(1))
                .andExpect(jsonPath("$.averageResponseTimeMs").value(300.0))
                .andExpect(jsonPath("$.openAlerts").value(1))
                .andExpect(jsonPath("$.serviceHealth.total").value(2))
                .andExpect(jsonPath("$.serviceHealth.up").value(1))
                .andExpect(jsonPath("$.serviceHealth.degraded").value(1))
                .andExpect(jsonPath("$.slowestServices[0].serviceName").value("payment-service"));

        mockMvc.perform(get("/v1/analytics/latency"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageResponseTimeMs").value(org.hamcrest.Matchers.greaterThan(0.0)))
                .andExpect(jsonPath("$.maxObservedMs").value(500))
                .andExpect(jsonPath("$.servicesByLatency[0].serviceName").value("payment-service"))
                .andExpect(jsonPath("$.recentSeries.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));
    }

    @Test
    @DisplayName("GET /v1/traces filters server-side by service, traceId, status, environment, and time range")
    void traceListSupportsMultiDimensionalFilters() throws Exception {
        Instant now = Instant.now();
        traceRepository.save(TraceEntity.builder()
                .traceId("trace-prod-order-001")
                .serviceName("order-service")
                .endpoint("/orders")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(80L)
                .timestamp(now.minus(10, ChronoUnit.MINUTES))
                .environment("production")
                .build());
        traceRepository.save(TraceEntity.builder()
                .traceId("trace-stg-pay-002")
                .serviceName("payment-service")
                .endpoint("/charge")
                .httpMethod("POST")
                .statusCode(503)
                .durationMs(410L)
                .timestamp(now.minus(2, ChronoUnit.HOURS))
                .environment("staging")
                .build());

        mockMvc.perform(get("/v1/traces")
                        .param("service", "order-service")
                        .param("status", "SUCCESS")
                        .param("environment", "production")
                        .param("traceId", "prod-order")
                        .param("from", now.minus(30, ChronoUnit.MINUTES).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].traceId").value("trace-prod-order-001"))
                .andExpect(jsonPath("$.content[0].environment").value("production"));

        mockMvc.perform(get("/v1/traces")
                        .param("status", "ERROR")
                        .param("environment", "staging"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].traceId").value("trace-stg-pay-002"));

        mockMvc.perform(get("/v1/traces").param("from", "not-an-iso-timestamp"))
                .andExpect(status().isBadRequest());
    }
}
