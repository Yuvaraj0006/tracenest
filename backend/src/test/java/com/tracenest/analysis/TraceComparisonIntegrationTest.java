package com.tracenest.analysis;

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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TraceComparisonIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    private String fastTraceId;
    private String slowTraceId;

    @BeforeEach
    void setUp() {
        spanRepository.deleteAll();
        traceRepository.deleteAll();

        fastTraceId = "cmpfast0000000000000000000000001";
        slowTraceId = "cmpslow0000000000000000000000002";
        Instant baseTime = Instant.parse("2026-12-05T10:00:00Z");

        TraceEntity fastTrace = traceRepository.save(TraceEntity.builder()
                .traceId(fastTraceId)
                .serviceName("order-service")
                .endpoint("/api/v1/checkout")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(140L)
                .timestamp(baseTime)
                .environment("production")
                .build());

        spanRepository.save(SpanEntity.builder()
                .spanId("cmp-fast-root")
                .traceId(fastTraceId)
                .serviceName("order-service")
                .operationName("POST /api/v1/checkout")
                .startTime(baseTime)
                .endTime(baseTime.plusMillis(140))
                .durationMs(140L)
                .status("OK")
                .trace(fastTrace)
                .build());

        spanRepository.save(SpanEntity.builder()
                .spanId("cmp-fast-pay")
                .parentSpanId("cmp-fast-root")
                .traceId(fastTraceId)
                .serviceName("payment-service")
                .operationName("POST /payments/authorize")
                .startTime(baseTime.plusMillis(15))
                .endTime(baseTime.plusMillis(105))
                .durationMs(90L)
                .status("OK")
                .trace(fastTrace)
                .build());

        TraceEntity slowTrace = traceRepository.save(TraceEntity.builder()
                .traceId(slowTraceId)
                .serviceName("order-service")
                .endpoint("/api/v1/checkout")
                .httpMethod("POST")
                .statusCode(504)
                .durationMs(980L)
                .timestamp(baseTime.plusSeconds(30))
                .environment("production")
                .build());

        spanRepository.save(SpanEntity.builder()
                .spanId("cmp-slow-root")
                .traceId(slowTraceId)
                .serviceName("order-service")
                .operationName("POST /api/v1/checkout")
                .startTime(baseTime.plusSeconds(30))
                .endTime(baseTime.plusSeconds(30).plusMillis(980))
                .durationMs(980L)
                .status("ERROR")
                .errorMessage("Downstream timeout on payment authorization")
                .trace(slowTrace)
                .build());

        spanRepository.save(SpanEntity.builder()
                .spanId("cmp-slow-pay")
                .parentSpanId("cmp-slow-root")
                .traceId(slowTraceId)
                .serviceName("payment-service")
                .operationName("POST /payments/authorize")
                .startTime(baseTime.plusSeconds(30).plusMillis(15))
                .endTime(baseTime.plusSeconds(30).plusMillis(945))
                .durationMs(930L)
                .status("ERROR")
                .errorMessage("Gateway socket read timed out")
                .trace(slowTrace)
                .build());
    }

    @Test
    @DisplayName("GET /v1/traces/compare is routed to comparison handler (not traceId lookup) and returns full diff")
    void compareTracesGetEndpointSucceeds() throws Exception {
        mockMvc.perform(get("/v1/traces/compare")
                        .param("traceA", fastTraceId)
                        .param("traceB", slowTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceIdA").value(fastTraceId))
                .andExpect(jsonPath("$.traceIdB").value(slowTraceId))
                .andExpect(jsonPath("$.attributionMetric").value("critical-path ms"))
                .andExpect(jsonPath("$.durationComparison.traceAMs").value(140))
                .andExpect(jsonPath("$.durationComparison.traceBMs").value(980))
                .andExpect(jsonPath("$.durationComparison.deltaMs").value(840))
                .andExpect(jsonPath("$.durationComparison.verdict").value("REGRESSION"))
                .andExpect(jsonPath("$.failedSpanComparison.traceACount").value(0))
                .andExpect(jsonPath("$.failedSpanComparison.traceBCount").value(2))
                .andExpect(jsonPath("$.latencyRegressionContributors[0].serviceName").value("payment-service"))
                .andExpect(jsonPath("$.latencyRegressionContributors[0].attributedDeltaMs").value(840))
                .andExpect(jsonPath("$.latencyRegressionContributors[0].attributionSharePct").value(100.0))
                .andExpect(jsonPath("$.errorComparison.newErrorMessages[0]").exists())
                .andExpect(jsonPath("$.insights.verdict").value("REGRESSION"))
                .andExpect(jsonPath("$.insights.headline").exists())
                .andExpect(jsonPath("$.insights.evidenceItems[0].category").exists());
    }

    @Test
    @DisplayName("POST /v1/traces/compare succeeds while removed /v1/analysis/traces/compare returns 404")
    void postCompareWorksAndDuplicateAnalysisPathIsRemoved() throws Exception {
        mockMvc.perform(post("/v1/traces/compare")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "traceA": "%s",
                                  "traceB": "%s"
                                }
                                """.formatted(fastTraceId, slowTraceId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.spanCountComparison.traceACount").value(2))
                .andExpect(jsonPath("$.spanCountComparison.traceBCount").value(2));

        mockMvc.perform(get("/v1/analysis/traces/compare")
                        .param("traceA", fastTraceId)
                        .param("traceB", slowTraceId))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Comparing identical trace returns UNCHANGED result cleanly")
    void identicalTraceReturnsUnchangedSummary() throws Exception {
        mockMvc.perform(get("/v1/traces/compare")
                        .param("traceA", fastTraceId)
                        .param("traceB", fastTraceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationComparison.deltaMs").value(0))
                .andExpect(jsonPath("$.durationComparison.verdict").value("UNCHANGED"))
                .andExpect(jsonPath("$.insights.verdict").value("UNCHANGED"))
                .andExpect(jsonPath("$.insights.headline").value("Identical trace selected for both baseline and target"))
                .andExpect(jsonPath("$.insights.limitations[0]").exists());
    }

    @Test
    @DisplayName("Returns 400 for missing/blank trace IDs and 404 when a trace does not exist")
    void validatesMissingAndUnknownTraces() throws Exception {
        mockMvc.perform(get("/v1/traces/compare")
                        .param("traceA", fastTraceId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/v1/traces/compare")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"traceA\":\"\",\"traceB\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/v1/traces/compare")
                        .param("traceA", fastTraceId)
                        .param("traceB", "non-existent-trace-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}
