package com.tracenest.anomaly;

import com.tracenest.anomaly.dto.DetectionRunResponse;
import com.tracenest.anomaly.service.AnomalyDetectionService;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.repository.AnomalyRepository;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "management.tracing.sampling.probability=0.0",
        "tracenest.anomaly.scheduler.enabled=false"
})
class AnomalyDetectionIntegrationTest {

    @Autowired
    private AnomalyDetectionService detectionService;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private MockMvc mockMvc;

    private Instant referenceTime;
    private Instant evalStart;
    private Instant baselineStart;

    @BeforeEach
    void setUp() {
        anomalyRepository.deleteAll();
        spanRepository.deleteAll();
        traceRepository.deleteAll();

        referenceTime = Instant.parse("2026-12-01T18:00:00Z");
        evalStart = referenceTime.minusSeconds(5 * 60L);
        baselineStart = evalStart.minusSeconds(60 * 60L);
    }

    @Test
    @DisplayName("Integration: detects latency, error rate, traffic spike, and span anomalies, prevents duplicates, and exposes REST APIs")
    void endToEndAnomalyDetectionDeduplicationAndRestApi() throws Exception {
        // Seed 3 historical 5-minute buckets (5 requests each = 15 baseline traces) for payment-service
        // All healthy (~50ms HTTP, ~20ms DB span)
        int seq = 0;
        for (int bucket = 1; bucket <= 3; bucket++) {
            Instant bucketStart = evalStart.minusSeconds(bucket * 5 * 60L);
            for (int i = 0; i < 5; i++) {
                String traceId = "base-trace-" + (++seq);
                Instant ts = bucketStart.plusSeconds(10L + i * 20L);
                TraceEntity t = TraceEntity.builder()
                        .traceId(traceId)
                        .serviceName("payment-service")
                        .endpoint("/v1/payments")
                        .httpMethod("POST")
                        .statusCode(200)
                        .durationMs(48L + (i % 5))
                        .timestamp(ts)
                        .build();
                t.addSpan(SpanEntity.builder()
                        .spanId("base-span-" + seq)
                        .traceId(traceId)
                        .serviceName("payment-service")
                        .operationName("authorizeCard")
                        .startTime(ts)
                        .endTime(ts.plusMillis(20L + (i % 3)))
                        .durationMs(20L + (i % 3))
                        .status("OK")
                        .build());
                traceRepository.saveAndFlush(t);
            }
        }

        // Seed evaluation window: 15 requests (traffic spike vs 5 req/bucket), high latency (420ms),
        // slow span (310ms), and high HTTP 500 error rate (6 / 15 = 40% vs 0% baseline)
        for (int i = 0; i < 15; i++) {
            String traceId = "eval-trace-" + i;
            Instant ts = evalStart.plusSeconds(15L + i * 10L);
            boolean isError = i < 6;
            boolean isSlow = i == 0;
            TraceEntity t = TraceEntity.builder()
                    .traceId(traceId)
                    .serviceName("payment-service")
                    .endpoint("/v1/payments")
                    .httpMethod("POST")
                    .statusCode(isError ? 500 : 200)
                    .durationMs(isSlow ? 420L : 52L)
                    .timestamp(ts)
                    .build();
            t.addSpan(SpanEntity.builder()
                    .spanId("eval-span-" + i)
                    .traceId(traceId)
                    .serviceName("payment-service")
                    .operationName("authorizeCard")
                    .startTime(ts)
                    .endTime(ts.plusMillis(isSlow ? 310L : 21L))
                    .durationMs(isSlow ? 310L : 21L)
                    .status(isError ? "ERROR" : "OK")
                    .build());
            traceRepository.saveAndFlush(t);
        }

        // First detection pass: creates persistent AnomalyEntity records
        DetectionRunResponse firstRun = detectionService.runDetection(referenceTime);
        assertThat(firstRun.skippedBecauseAlreadyRunning()).isFalse();
        assertThat(firstRun.tracesEvaluated()).isEqualTo(30);
        assertThat(firstRun.spansEvaluated()).isEqualTo(30);
        assertThat(firstRun.newAnomaliesCreated()).isEqualTo(4); // LATENCY_SPIKE, HIGH_ERROR_RATE, TRAFFIC_SPIKE, SPAN_DURATION_ANOMALY
        assertThat(firstRun.existingAnomaliesUpdated()).isZero();
        assertThat(anomalyRepository.count()).isEqualTo(4);

        // Second detection pass on same active window (e.g., repeated scheduler run 10s later): must NOT duplicate rows!
        DetectionRunResponse secondRun = detectionService.runDetection(referenceTime.plusSeconds(10));
        assertThat(secondRun.newAnomaliesCreated()).isZero();
        assertThat(secondRun.existingAnomaliesUpdated()).isEqualTo(4);
        assertThat(anomalyRepository.count()).isEqualTo(4);

        // Verify GET /v1/anomalies
        mockMvc.perform(get("/v1/anomalies?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content", hasSize(4)))
                .andExpect(jsonPath("$.content[0].occurrenceCount").value(2));

        // Verify GET /v1/anomalies?type=LATENCY_SPIKE
        mockMvc.perform(get("/v1/anomalies?type=LATENCY_SPIKE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].observedValue").value(420.0))
                .andExpect(jsonPath("$.content[0].severity").value("CRITICAL"));

        // Verify GET /v1/anomalies/services/{serviceName}
        mockMvc.perform(get("/v1/anomalies/services/payment-service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4));

        // Verify GET /v1/anomalies/{id}
        UUID existingId = anomalyRepository.findAll().get(0).getId();
        mockMvc.perform(get("/v1/anomalies/{id}", existingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anomalyId").value(existingId.toString()))
                .andExpect(jsonPath("$.serviceName").value("payment-service"));

        // Verify GET /v1/anomalies/summary
        mockMvc.perform(get("/v1/anomalies/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAnomalies").value(4))
                .andExpect(jsonPath("$.countsByType.LATENCY_SPIKE").value(1))
                .andExpect(jsonPath("$.countsByType.HIGH_ERROR_RATE").value(1))
                .andExpect(jsonPath("$.countsByType.TRAFFIC_SPIKE").value(1))
                .andExpect(jsonPath("$.countsByType.SPAN_DURATION_ANOMALY").value(1))
                .andExpect(jsonPath("$.countsByService.payment-service").value(4));
    }
}
