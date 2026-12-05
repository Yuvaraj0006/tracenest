package com.tracenest.rca;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.rca.dto.RootCauseAnalysisResponse;
import com.tracenest.rca.model.IncidentStatus;
import com.tracenest.rca.service.RootCauseAnalysisService;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.IncidentRepository;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "management.tracing.sampling.probability=0.0",
        "tracenest.anomaly.scheduler.enabled=false"
})
class RcaIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RootCauseAnalysisService rcaService;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private AnomalyRepository anomalyRepository;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    private Instant baseTime;

    @BeforeEach
    void setUp() {
        incidentRepository.deleteAll();
        anomalyRepository.deleteAll();
        spanRepository.deleteAll();
        traceRepository.deleteAll();
        baseTime = Instant.parse("2026-12-02T11:00:00Z");
    }

    @Test
    @DisplayName("Integration: correlates anomalies, isolates slow/failing downstream dependency, and prevents duplicate incidents")
    void correlatedMultiServiceIncidentAndDuplicatePrevention() throws Exception {
        // Persist 2 failing slow traces across api-gateway -> order-service -> payment-db
        String t1Id = "rca-trace-001";
        String t2Id = "rca-trace-002";

        saveDistributedTrace(t1Id, baseTime, 500, 620L, 540L);
        saveDistributedTrace(t2Id, baseTime.plusSeconds(20), 500, 580L, 500L);

        // Two correlated anomalies in the same incident window
        AnomalyEntity gatewayLatency = anomalyRepository.saveAndFlush(AnomalyEntity.builder()
                .serviceName("api-gateway")
                .anomalyType(AnomalyType.LATENCY_SPIKE)
                .severity(AnomalySeverity.HIGH)
                .observedValue(620.0)
                .expectedBaseline(60.0)
                .baselineStdDev(5.0)
                .deviationScore(6.5)
                .metricUnit("ms")
                .detectedAt(baseTime.plusSeconds(30))
                .lastSeenAt(baseTime.plusSeconds(30))
                .occurrenceCount(1)
                .deduplicationKey("RCA-INT-GW-1")
                .explanation("Gateway response time spiked to 620ms")
                .relatedTraceIds(List.of(t1Id, t2Id))
                .build());

        AnomalyEntity dbSpanAnomaly = anomalyRepository.saveAndFlush(AnomalyEntity.builder()
                .serviceName("payment-db")
                .operationName("UPDATE ledger_balance")
                .anomalyType(AnomalyType.SPAN_DURATION_ANOMALY)
                .severity(AnomalySeverity.CRITICAL)
                .observedValue(540.0)
                .expectedBaseline(15.0)
                .baselineStdDev(2.0)
                .deviationScore(9.0)
                .metricUnit("ms")
                .detectedAt(baseTime.plusSeconds(35))
                .lastSeenAt(baseTime.plusSeconds(35))
                .occurrenceCount(1)
                .deduplicationKey("RCA-INT-DB-1")
                .explanation("Database span spiked to 540ms")
                .relatedTraceIds(List.of(t1Id, t2Id))
                .build());

        // Trigger RCA via POST /v1/rca/analyze/{anomalyId}
        mockMvc.perform(post("/v1/rca/analyze/{anomalyId}", gatewayLatency.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.conclusive").value(true))
                .andExpect(jsonPath("$.affectedOperation").value("UPDATE ledger_balance"))
                .andExpect(jsonPath("$.suspectedRootCause", containsString("payment-db")))
                .andExpect(jsonPath("$.relatedAnomalyIds", hasSize(2)))
                .andExpect(jsonPath("$.examinedTraceIds", hasSize(2)))
                .andExpect(jsonPath("$.evidence").isNotEmpty())
                .andExpect(jsonPath("$.contributingFactors").isNotEmpty())
                .andExpect(jsonPath("$.recommendedInvestigation").isNotEmpty());

        assertThat(incidentRepository.count()).isEqualTo(1);

        // Re-running analysis on the second correlated anomaly MUST reuse the exact same incident (0 duplicates!)
        RootCauseAnalysisResponse secondCall = rcaService.analyzeAnomaly(dbSpanAnomaly.getId());
        assertThat(incidentRepository.count()).isEqualTo(1);
        assertThat(secondCall.confidenceScore()).isGreaterThan(0.75);

        // Verify GET /v1/rca/anomalies/{anomalyId}
        mockMvc.perform(get("/v1/rca/anomalies/{anomalyId}", dbSpanAnomaly.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(secondCall.incidentId().toString()))
                .andExpect(jsonPath("$.affectedOperation").value("UPDATE ledger_balance"));

        // Verify GET /v1/rca/incidents and GET /v1/rca/incidents/{incidentId}
        mockMvc.perform(get("/v1/rca/incidents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/v1/rca/incidents/{incidentId}", secondCall.incidentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.severity").value("CRITICAL"));
    }

    @Test
    @DisplayName("Integration: insufficient telemetry yields INCONCLUSIVE diagnosis without inventing causes")
    void insufficientTelemetryReturnsInconclusive() throws Exception {
        AnomalyEntity isolated = anomalyRepository.saveAndFlush(AnomalyEntity.builder()
                .serviceName("orphan-worker")
                .anomalyType(AnomalyType.TRAFFIC_DROP)
                .severity(AnomalySeverity.MEDIUM)
                .observedValue(0.0)
                .expectedBaseline(30.0)
                .deviationScore(-4.2)
                .metricUnit("requests/5m")
                .detectedAt(baseTime)
                .lastSeenAt(baseTime)
                .occurrenceCount(1)
                .deduplicationKey("RCA-INT-EMPTY-1")
                .explanation("Traffic dropped to 0")
                .relatedTraceIds(List.of())
                .build());

        mockMvc.perform(post("/v1/rca/analyze/{anomalyId}", isolated.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(IncidentStatus.INCONCLUSIVE.name()))
                .andExpect(jsonPath("$.conclusive").value(false))
                .andExpect(jsonPath("$.confidenceLevel").value("INCONCLUSIVE"))
                .andExpect(jsonPath("$.suspectedRootCause", containsString("Inconclusive")))
                .andExpect(jsonPath("$.confidenceScore").value(0.05));

        // Unanalyzed or missing anomaly lookup returns 404
        mockMvc.perform(get("/v1/rca/anomalies/{anomalyId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private void saveDistributedTrace(
            String traceId,
            Instant start,
            int statusCode,
            long totalMs,
            long dbMs
    ) {
        TraceEntity trace = TraceEntity.builder()
                .traceId(traceId)
                .serviceName("api-gateway")
                .endpoint("/v1/orders")
                .httpMethod("POST")
                .statusCode(statusCode)
                .durationMs(totalMs)
                .timestamp(start)
                .build();

        trace.addSpan(SpanEntity.builder()
                .spanId(traceId + "-gw")
                .parentSpanId(null)
                .traceId(traceId)
                .serviceName("api-gateway")
                .operationName("POST /v1/orders")
                .startTime(start)
                .endTime(start.plusMillis(totalMs))
                .durationMs(totalMs)
                .status("ERROR")
                .build());

        trace.addSpan(SpanEntity.builder()
                .spanId(traceId + "-ord")
                .parentSpanId(traceId + "-gw")
                .traceId(traceId)
                .serviceName("order-service")
                .operationName("createOrder")
                .startTime(start.plusMillis(20))
                .endTime(start.plusMillis(totalMs - 20))
                .durationMs(totalMs - 40)
                .status("ERROR")
                .build());

        trace.addSpan(SpanEntity.builder()
                .spanId(traceId + "-db")
                .parentSpanId(traceId + "-ord")
                .traceId(traceId)
                .serviceName("payment-db")
                .operationName("UPDATE ledger_balance")
                .startTime(start.plusMillis(40))
                .endTime(start.plusMillis(40 + dbMs))
                .durationMs(dbMs)
                .status("ERROR")
                .build());

        traceRepository.saveAndFlush(trace);
    }
}
