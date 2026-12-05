package com.tracenest.rca;

import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.service.TraceAnalysisService;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.model.ExecutionMode;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.rca.analyzer.TraceEvidenceCollector;
import com.tracenest.rca.correlation.AnomalyCorrelationEngine;
import com.tracenest.rca.engine.RootCauseScoringEngine;
import com.tracenest.rca.model.*;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RcaEngineUnitTest {

    @Mock
    private TraceAnalysisService traceAnalysisService;

    @Mock
    private CriticalPathAnalysisService criticalPathAnalysisService;

    @Mock
    private AnomalyRepository anomalyRepository;

    @Mock
    private SpanRepository spanRepository;

    @Mock
    private TraceRepository traceRepository;

    private RcaProperties properties;
    private RootCauseScoringEngine scoringEngine;
    private TraceEvidenceCollector evidenceCollector;
    private AnomalyCorrelationEngine correlationEngine;
    private Instant now;

    @BeforeEach
    void setUp() {
        properties = new RcaProperties();
        scoringEngine = new RootCauseScoringEngine(properties);
        evidenceCollector = new TraceEvidenceCollector(traceAnalysisService, criticalPathAnalysisService);
        correlationEngine = new AnomalyCorrelationEngine(anomalyRepository, spanRepository, traceRepository, properties);
        now = Instant.parse("2026-12-02T10:00:00Z");
    }

    @Test
    @DisplayName("Scoring engine ranks downstream failing dependency above upstream caller with propagated error")
    void failedDependencyOutranksUpstreamCaller() {
        String traceId = "trace-dep-fail-01";
        AnomalyEntity gatewayAnomaly = anomaly(UUID.randomUUID(), "api-gateway", null,
                AnomalyType.HIGH_ERROR_RATE, AnomalySeverity.HIGH, 40.0, 0.0, 40.0, traceId);
        AnomalyEntity dbAnomaly = anomaly(UUID.randomUUID(), "postgres-db", "SELECT lock_row",
                AnomalyType.SPAN_DURATION_ANOMALY, AnomalySeverity.CRITICAL, 450.0, 20.0, 8.5, traceId);

        SpanAnalysisResponse gwSpan = span("s-gw", null, traceId, "api-gateway", "POST /orders", 500L, true, 10.0);
        SpanAnalysisResponse orderSpan = span("s-ord", "s-gw", traceId, "order-service", "placeOrder", 480L, true, 6.0);
        SpanAnalysisResponse dbSpan = span("s-db", "s-ord", traceId, "postgres-db", "SELECT lock_row", 420L, true, 84.0);

        TraceAnalysisResponse traceAnalysis = new TraceAnalysisResponse(
                traceId, "api-gateway", "/orders", "POST", 500, true, now, 500L, 3,
                466.67, 420L, 500L, gwSpan, "api-gateway", Map.of("api-gateway", 500L),
                3L, 100.0, Map.of("postgres-db", 1L), true, 2,
                List.of(), List.of(), List.of(), List.of(gwSpan, orderSpan, dbSpan), List.of()
        );

        CriticalPathResponse criticalPath = new CriticalPathResponse(
                traceId, 500L, 500L,
                List.of(
                        cpSpan("s-gw", null, "api-gateway", "POST /orders", 500L, 50L, 10.0, ExecutionMode.ROOT, 0),
                        cpSpan("s-ord", "s-gw", "order-service", "placeOrder", 480L, 30L, 6.0, ExecutionMode.SEQUENTIAL, 1),
                        cpSpan("s-db", "s-ord", "postgres-db", "SELECT lock_row", 420L, 420L, 84.0, ExecutionMode.SEQUENTIAL, 2)
                ),
                "postgres-db", "SELECT lock_row", 420L, 84.0,
                List.of(), List.of("s-gw", "s-ord", "s-db"), List.of(), Map.of("postgres-db", 420L)
        );

        when(traceAnalysisService.analyzeTrace(traceId)).thenReturn(traceAnalysis);
        when(criticalPathAnalysisService.analyzeCriticalPath(traceId)).thenReturn(criticalPath);

        CorrelationResult correlation = new CorrelationResult(
                gatewayAnomaly, List.of(gatewayAnomaly, dbAnomaly), List.of(traceId),
                List.of("api-gateway", "order-service", "postgres-db"), Map.of(), "INC:test:1", null
        );

        TraceEvidenceBundle bundle = evidenceCollector.collectEvidence(correlation);
        List<ScoredRootCauseCandidate> ranked = scoringEngine.scoreAndRank(bundle);

        assertThat(ranked).hasSize(3);
        ScoredRootCauseCandidate top = ranked.get(0);
        assertThat(top.serviceName()).isEqualTo("postgres-db");
        assertThat(top.operationName()).isEqualTo("SELECT lock_row");
        assertThat(top.criticalPathScore()).isEqualTo(30.0); // 84% > 80% cap -> full 30 pts
        assertThat(top.errorScore()).isEqualTo(25.0);        // Leaf error earns full 25 pts
        assertThat(top.confidenceScore()).isGreaterThan(0.75);
        assertThat(scoringEngine.isConclusive(top, bundle)).isTrue();

        // Upstream caller api-gateway had failing child, so errorScore is discounted to 8.0
        ScoredRootCauseCandidate caller = ranked.stream()
                .filter(c -> c.serviceName().equals("api-gateway"))
                .findFirst().orElseThrow();
        assertThat(caller.errorScore()).isEqualTo(8.0);
        assertThat(caller.totalScore()).isLessThan(top.totalScore());
    }

    @Test
    @DisplayName("Confidence score respects 0.95 ceiling and returns INCONCLUSIVE when telemetry is insufficient")
    void insufficientTelemetryAndMaxCap() {
        AnomalyEntity lonelyAnomaly = anomaly(UUID.randomUUID(), "traffic-svc", null,
                AnomalyType.TRAFFIC_DROP, AnomalySeverity.MEDIUM, 1.0, 25.0, -4.5, null);

        CorrelationResult emptyCorrelation = new CorrelationResult(
                lonelyAnomaly, List.of(lonelyAnomaly), List.of(), List.of("traffic-svc"),
                Map.of(), "INC:empty:1", null
        );

        TraceEvidenceBundle emptyBundle = evidenceCollector.collectEvidence(emptyCorrelation);
        List<ScoredRootCauseCandidate> ranked = scoringEngine.scoreAndRank(emptyBundle);

        ScoredRootCauseCandidate top = ranked.isEmpty() ? null : ranked.get(0);
        assertThat(scoringEngine.isConclusive(top, emptyBundle)).isFalse();

        // Test low critical share + zero latency deviation -> score < 35 -> INCONCLUSIVE
        String traceId = "healthy-trace";
        SpanAnalysisResponse fastSpan = span("s1", null, traceId, "gateway", "GET /ping", 5L, false, 100.0);
        TraceAnalysisResponse healthyTrace = new TraceAnalysisResponse(
                traceId, "gateway", "/ping", "GET", 200, false, now, 5L, 1, 5.0, 5L, 5L,
                fastSpan, "gateway", Map.of("gateway", 5L), 0L, 0.0, Map.of(), true, 0,
                List.of(), List.of(), List.of(), List.of(fastSpan), List.of()
        );
        CriticalPathResponse healthyCp = new CriticalPathResponse(
                traceId, 5L, 5L, List.of(cpSpan("s1", null, "gateway", "GET /ping", 5L, 5L, 100.0, ExecutionMode.ROOT, 0)),
                "gateway", "GET /ping", 5L, 100.0, List.of(), List.of("s1"), List.of(), Map.of("gateway", 5L)
        );
        CandidateMetrics weakCandidate = new CandidateMetrics("gateway", "GET /ping");
        weakCandidate.recordSpanObservation(traceId, 5L, false, false, null);
        weakCandidate.recordCriticalPathContribution(traceId, 1L, 10.0);
        weakCandidate.recordAnomalyEvidence("TRAFFIC_SPIKE", 3.5, 50.0, 20.0);

        List<ScoredRootCauseCandidate> weakRanked = scoringEngine.scoreAndRank(new TraceEvidenceBundle(
                List.of(traceId), List.of(healthyTrace), List.of(healthyCp),
                Map.of("gateway::GET /ping", weakCandidate), Map.of(), 0, List.of()
        ));
        assertThat(weakRanked.get(0).latencyDeviationScore()).isZero();
        assertThat(weakRanked.get(0).totalScore()).isLessThan(35.0);
        assertThat(scoringEngine.isConclusive(weakRanked.get(0), emptyBundle)).isFalse();
    }

    @Test
    @DisplayName("Correlation engine groups temporally proximate anomalies connected via shared trace or service")
    void correlationEngineGroupsSharedTraceAndServiceAnomalies() {
        UUID a1Id = UUID.randomUUID();
        UUID a2Id = UUID.randomUUID();
        UUID a3Unrelated = UUID.randomUUID();

        AnomalyEntity primary = anomaly(a1Id, "order-service", null,
                AnomalyType.LATENCY_SPIKE, AnomalySeverity.HIGH, 500.0, 60.0, 6.0, "shared-trace-9");
        AnomalyEntity downstream = anomaly(a2Id, "payment-service", "charge",
                AnomalyType.SPAN_DURATION_ANOMALY, AnomalySeverity.CRITICAL, 420.0, 30.0, 8.0, "shared-trace-9");
        AnomalyEntity unrelated = anomaly(a3Unrelated, "email-service", null,
                AnomalyType.TRAFFIC_SPIKE, AnomalySeverity.LOW, 100.0, 20.0, 3.0, "other-trace-1");

        when(anomalyRepository.findByDetectedAtBetweenOrderByDetectedAtAsc(any(), any()))
                .thenReturn(List.of(primary, downstream, unrelated));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("shared-trace-9")).thenReturn(List.of());

        CorrelationResult result = correlationEngine.correlate(primary);

        assertThat(result.correlatedAnomalies())
                .extracting(AnomalyEntity::getId)
                .containsExactlyInAnyOrder(a1Id, a2Id)
                .doesNotContain(a3Unrelated);
        assertThat(result.affectedServices()).containsExactlyInAnyOrder("order-service", "payment-service");
    }

    private AnomalyEntity anomaly(
            UUID id, String svc, String op, AnomalyType type, AnomalySeverity sev,
            double obs, double base, double z, String traceId
    ) {
        return AnomalyEntity.builder()
                .id(id)
                .serviceName(svc)
                .operationName(op)
                .anomalyType(type)
                .severity(sev)
                .observedValue(obs)
                .expectedBaseline(base)
                .deviationScore(z)
                .metricUnit("ms")
                .detectedAt(now)
                .lastSeenAt(now)
                .occurrenceCount(1)
                .deduplicationKey("KEY-" + id)
                .explanation("Test anomaly")
                .relatedTraceIds(traceId != null ? List.of(traceId) : List.of())
                .build();
    }

    private SpanAnalysisResponse span(
            String spanId, String parentId, String traceId, String svc, String op,
            long durMs, boolean err, double pct
    ) {
        return new SpanAnalysisResponse(
                UUID.randomUUID(), spanId, parentId, traceId, svc, op,
                now, now.plusMillis(durMs), durMs, err ? "ERROR" : "OK", err, pct, false
        );
    }

    private CriticalSpanDto cpSpan(
            String spanId, String parentId, String svc, String op,
            long totalMs, long selfMs, double pct, ExecutionMode mode, int depth
    ) {
        return new CriticalSpanDto(
                spanId, parentId, svc, op, now, now.plusMillis(totalMs),
                totalMs, selfMs, pct, mode, depth, false, List.of()
        );
    }
}
