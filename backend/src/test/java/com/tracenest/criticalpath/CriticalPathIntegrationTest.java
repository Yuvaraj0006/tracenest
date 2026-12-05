package com.tracenest.criticalpath;

import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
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

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "management.tracing.sampling.probability=0.0")
class CriticalPathIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    private Instant baseTime;

    @BeforeEach
    void setUp() {
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        baseTime = Instant.parse("2026-12-01T15:00:00Z");
    }

    @Test
    @DisplayName("Integration: critical-path and bottlenecks accurately resolve nested + parallel spans from JPA")
    void criticalPathAndBottlenecksEndToEnd() throws Exception {
        String traceId = "cp-int-trace-001";
        TraceEntity trace = TraceEntity.builder()
                .traceId(traceId)
                .serviceName("api-gateway")
                .endpoint("/v1/checkout")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(300L)
                .timestamp(baseTime)
                .build();

        // Root [0..300]
        trace.addSpan(span("cp-root", null, traceId, "api-gateway", "POST /v1/checkout", 0, 300, 300L));
        // Parallel siblings [20..80] (fast) and [20..260] (slow)
        trace.addSpan(span("cp-inv", "cp-root", traceId, "inventory-service", "checkAvailability", 20, 80, 60L));
        trace.addSpan(span("cp-pay", "cp-root", traceId, "payment-service", "processCard", 20, 260, 240L));
        // Nested DB span inside cp-pay [40..230] (190ms)
        trace.addSpan(span("cp-db", "cp-pay", traceId, "ledger-db", "INSERT payment_txn", 40, 230, 190L));

        traceRepository.saveAndFlush(trace);

        mockMvc.perform(get("/v1/analysis/traces/{traceId}/critical-path", traceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value(traceId))
                .andExpect(jsonPath("$.totalTraceDurationMs").value(300))
                .andExpect(jsonPath("$.criticalPathDurationMs").value(300))
                .andExpect(jsonPath("$.criticalPathSpans", hasSize(3)))
                .andExpect(jsonPath("$.criticalPathSpans[0].spanId").value("cp-root"))
                .andExpect(jsonPath("$.criticalPathSpans[0].criticalContributionMs").value(60))
                .andExpect(jsonPath("$.criticalPathSpans[1].spanId").value("cp-pay"))
                .andExpect(jsonPath("$.criticalPathSpans[1].criticalContributionMs").value(50))
                .andExpect(jsonPath("$.criticalPathSpans[2].spanId").value("cp-db"))
                .andExpect(jsonPath("$.criticalPathSpans[2].criticalContributionMs").value(190))
                .andExpect(jsonPath("$.slowestService").value("ledger-db"))
                .andExpect(jsonPath("$.slowestOperation").value("INSERT payment_txn"))
                .andExpect(jsonPath("$.bottleneckDurationMs").value(190))
                .andExpect(jsonPath("$.parallelSpanIds", containsInAnyOrder("cp-inv", "cp-pay")));

        mockMvc.perform(get("/v1/analysis/traces/{traceId}/bottlenecks", traceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value(traceId))
                .andExpect(jsonPath("$.primaryBottleneck.spanId").value("cp-db"))
                .andExpect(jsonPath("$.primaryBottleneck.severity").value("CRITICAL"))
                .andExpect(jsonPath("$.parallelWorkShadowedMs").value(60))
                .andExpect(jsonPath("$.serviceBottlenecks[0].serviceName").value("ledger-db"))
                .andExpect(jsonPath("$.serviceBottlenecks[0].criticalLatencyMs").value(190));
    }

    @Test
    @DisplayName("Integration: critical-path returns 404 for unknown trace and 400 for blank traceId")
    void criticalPathErrorStatusCodes() throws Exception {
        mockMvc.perform(get("/v1/analysis/traces/{traceId}/critical-path", "non-existent"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/v1/analysis/traces/{traceId}/bottlenecks", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private SpanEntity span(
            String spanId,
            String parentSpanId,
            String traceId,
            String serviceName,
            String operationName,
            long startOffsetMs,
            long endOffsetMs,
            long durationMs
    ) {
        return SpanEntity.builder()
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .traceId(traceId)
                .serviceName(serviceName)
                .operationName(operationName)
                .startTime(baseTime.plusMillis(startOffsetMs))
                .endTime(baseTime.plusMillis(endOffsetMs))
                .durationMs(durationMs)
                .status("OK")
                .build();
    }
}
