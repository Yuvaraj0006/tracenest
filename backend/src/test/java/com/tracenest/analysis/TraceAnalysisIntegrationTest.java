package com.tracenest.analysis;

import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TraceAnalysisIntegrationTest – End-to-end integration tests verifying JPQL aggregations,
 * hierarchy reconstruction, error analytics, slow-span pagination, and HTTP endpoints
 * against real persisted JPA entities.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "management.tracing.sampling.probability=0.0")
class TraceAnalysisIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    private Instant baseTime;

    @BeforeEach
    void setUp() {
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        serviceRepository.deleteAll();
        baseTime = Instant.parse("2026-12-01T12:00:00Z");
    }

    @Test
    @DisplayName("Full integration: trace analysis, service aggregation, slow-spans sorting, and error metrics")
    void fullAnalysisWorkflowIntegration() throws Exception {
        serviceRepository.saveAndFlush(ServiceEntity.builder()
                .serviceName("order-service")
                .serviceDescription("Order orchestrator")
                .serviceStatus("ACTIVE")
                .build());
        serviceRepository.saveAndFlush(ServiceEntity.builder()
                .serviceName("payment-service")
                .serviceDescription("Payment gateway")
                .serviceStatus("DEGRADED")
                .build());
        serviceRepository.saveAndFlush(ServiceEntity.builder()
                .serviceName("inventory-service")
                .serviceDescription("Idle service with zero traces")
                .serviceStatus("ACTIVE")
                .build());

        // Trace 1: Healthy multi-span trace
        TraceEntity t1 = TraceEntity.builder()
                .traceId("int-trace-001")
                .serviceName("order-service")
                .endpoint("/v1/orders")
                .httpMethod("POST")
                .statusCode(201)
                .durationMs(200L)
                .timestamp(baseTime)
                .build();
        t1.addSpan(SpanEntity.builder()
                .spanId("int-s1")
                .parentSpanId(null)
                .traceId("int-trace-001")
                .serviceName("order-service")
                .operationName("createOrder")
                .startTime(baseTime)
                .endTime(baseTime.plusMillis(200))
                .durationMs(200L)
                .status("OK")
                .build());
        t1.addSpan(SpanEntity.builder()
                .spanId("int-s2")
                .parentSpanId("int-s1")
                .traceId("int-trace-001")
                .serviceName("payment-service")
                .operationName("authorizePayment")
                .startTime(baseTime.plusMillis(20))
                .endTime(baseTime.plusMillis(160))
                .durationMs(140L)
                .status("OK")
                .build());
        traceRepository.saveAndFlush(t1);

        // Trace 2: Failed HTTP trace with missing parent span and error span
        TraceEntity t2 = TraceEntity.builder()
                .traceId("int-trace-002")
                .serviceName("payment-service")
                .endpoint("/v1/payments")
                .httpMethod("POST")
                .statusCode(502)
                .durationMs(450L)
                .timestamp(baseTime.plusSeconds(10))
                .build();
        t2.addSpan(SpanEntity.builder()
                .spanId("int-s3")
                .parentSpanId("ghost-parent-span")
                .traceId("int-trace-002")
                .serviceName("payment-service")
                .operationName("gatewayTimeout")
                .startTime(baseTime.plusSeconds(10))
                .endTime(baseTime.plusSeconds(10).plusMillis(450))
                .durationMs(450L)
                .status("ERROR")
                .build());
        traceRepository.saveAndFlush(t2);

        // 1. Analyze Trace 1
        mockMvc.perform(get("/v1/analysis/traces/int-trace-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("int-trace-001"))
                .andExpect(jsonPath("$.totalDurationMs").value(200))
                .andExpect(jsonPath("$.spanCount").value(2))
                .andExpect(jsonPath("$.averageSpanDurationMs").value(170.0))
                .andExpect(jsonPath("$.slowestSpan.spanId").value("int-s1"))
                .andExpect(jsonPath("$.slowestService").value("order-service"))
                .andExpect(jsonPath("$.traceComplete").value(true))
                .andExpect(jsonPath("$.spanHierarchy", hasSize(1)))
                .andExpect(jsonPath("$.spanHierarchy[0].children[0].spanId").value("int-s2"));

        // 2. Analyze Trace 2 (missing parent + error)
        mockMvc.perform(get("/v1/analysis/traces/int-trace-002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedRequest").value(true))
                .andExpect(jsonPath("$.errorSpanCount").value(1))
                .andExpect(jsonPath("$.errorPercentage").value(100.0))
                .andExpect(jsonPath("$.traceComplete").value(false))
                .andExpect(jsonPath("$.missingParentSpanIds", hasItem("ghost-parent-span")))
                .andExpect(jsonPath("$.orphanedSpanIds", hasItem("int-s3")))
                .andExpect(jsonPath("$.relationshipIssues", hasItem(containsString("missing parent span"))));

        // 3. Service Performance Aggregation (all 3 registered services including 0-trace inventory-service)
        mockMvc.perform(get("/v1/analysis/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].serviceName").value("inventory-service"))
                .andExpect(jsonPath("$[0].totalRequests").value(0))
                .andExpect(jsonPath("$[0].errorPercentage").value(0.0))
                .andExpect(jsonPath("$[1].serviceName").value("order-service"))
                .andExpect(jsonPath("$[1].averageResponseTimeMs").value(200.0))
                .andExpect(jsonPath("$[1].errorCount").value(0))
                .andExpect(jsonPath("$[2].serviceName").value("payment-service"))
                .andExpect(jsonPath("$[2].totalRequests").value(1))
                .andExpect(jsonPath("$[2].errorCount").value(1))
                .andExpect(jsonPath("$[2].errorPercentage").value(100.0));

        // 4. Slow Spans paginated descending by durationMs
        mockMvc.perform(get("/v1/analysis/slow-spans?page=0&size=2&sortBy=durationMs&sortDir=desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].spanId").value("int-s3"))
                .andExpect(jsonPath("$.content[0].durationMs").value(450))
                .andExpect(jsonPath("$.content[1].spanId").value("int-s1"))
                .andExpect(jsonPath("$.content[1].durationMs").value(200));

        // 5. Error Statistics Aggregation
        mockMvc.perform(get("/v1/analysis/errors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTraces").value(2))
                .andExpect(jsonPath("$.failedTraceCount").value(1))
                .andExpect(jsonPath("$.traceErrorPercentage").value(50.0))
                .andExpect(jsonPath("$.totalSpans").value(3))
                .andExpect(jsonPath("$.errorSpanCount").value(1))
                .andExpect(jsonPath("$.spanErrorPercentage").value(33.33))
                .andExpect(jsonPath("$.recentFailedTraces[0].traceId").value("int-trace-002"))
                .andExpect(jsonPath("$.recentErrorSpans[0].spanId").value("int-s3"));
    }

    @Test
    @DisplayName("Integration: empty datasets and invalid trace IDs behave safely")
    void emptyDatasetsAndInvalidIds() throws Exception {
        mockMvc.perform(get("/v1/analysis/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/v1/analysis/slow-spans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/v1/analysis/errors"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTraces").value(0))
                .andExpect(jsonPath("$.traceErrorPercentage").value(0.0))
                .andExpect(jsonPath("$.spanErrorPercentage").value(0.0));

        mockMvc.perform(get("/v1/analysis/traces/{traceId}", "non-existent-trace-xyz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/v1/analysis/traces/{traceId}", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/v1/analysis/slow-spans?sortBy=nonExistentField"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
