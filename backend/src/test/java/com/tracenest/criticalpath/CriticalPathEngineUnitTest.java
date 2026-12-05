package com.tracenest.criticalpath;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.criticalpath.algorithm.CriticalPathCalculator;
import com.tracenest.criticalpath.analyzer.ExecutionGraphBuilder;
import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CriticalPathEngineUnitTest {

    @Mock
    private TraceRepository traceRepository;

    @Mock
    private SpanRepository spanRepository;

    private CriticalPathAnalysisService service;
    private Instant t0;

    @BeforeEach
    void setUp() {
        ExecutionTimeAnalyzer executionTimeAnalyzer = new ExecutionTimeAnalyzer();
        ExecutionGraphBuilder graphBuilder = new ExecutionGraphBuilder(executionTimeAnalyzer);
        CriticalPathCalculator calculator = new CriticalPathCalculator();
        service = new CriticalPathAnalysisService(traceRepository, spanRepository, graphBuilder, calculator);
        t0 = Instant.parse("2026-12-01T14:00:00Z");
    }

    @Test
    @DisplayName("Simple sequential spans attribute self-times accurately without double counting parent")
    void simpleSequentialSpans() {
        String traceId = "seq-trace-001";
        TraceEntity trace = trace(traceId, "api-gateway", 100L);
        SpanEntity gateway = span("s1", null, traceId, "api-gateway", "POST /checkout", 0, 100, 100L);
        SpanEntity auth = span("s2", "s1", traceId, "auth-service", "validateJwt", 10, 40, 30L);
        SpanEntity order = span("s3", "s1", traceId, "order-service", "createOrder", 40, 90, 50L);

        mockTraceAndSpans(traceId, trace, List.of(gateway, auth, order));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.totalTraceDurationMs()).isEqualTo(100L);
        assertThat(response.criticalPathDurationMs()).isEqualTo(100L);
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::spanId)
                .containsExactly("s1", "s2", "s3");
        // s1 self-time: [0..10] + [90..100] = 20ms; s2 = 30ms; s3 = 50ms
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::criticalContributionMs)
                .containsExactly(20L, 30L, 50L);
        assertThat(response.slowestService()).isEqualTo("order-service");
        assertThat(response.slowestOperation()).isEqualTo("createOrder");
        assertThat(response.bottleneckDurationMs()).isEqualTo(50L);
        assertThat(response.latencyContributionPercentage()).isEqualTo(50.0);
        assertThat(response.sequentialSpanIds()).containsExactlyInAnyOrder("s1", "s2", "s3");
        assertThat(response.parallelSpanIds()).isEmpty();
        assertThat(response.analysisWarnings()).isEmpty();
    }

    @Test
    @DisplayName("Parallel overlapping spans are NOT double-counted and slowest parallel sibling determines critical path")
    void parallelSpansAvoidDoubleCounting() {
        String traceId = "par-trace-002";
        TraceEntity trace = trace(traceId, "api-gateway", 200L);
        SpanEntity root = span("s-root", null, traceId, "api-gateway", "GET /dashboard", 0, 200, 200L);
        // Three parallel fan-out calls running concurrently inside [20..180]
        SpanEntity fastCatalog = span("s-cat", "s-root", traceId, "catalog-service", "fetchCatalog", 20, 60, 40L);
        SpanEntity medUser = span("s-user", "s-root", traceId, "user-service", "fetchProfile", 20, 90, 70L);
        SpanEntity slowPricing = span("s-price", "s-root", traceId, "pricing-service", "computeQuotes", 20, 180, 160L);

        mockTraceAndSpans(traceId, trace, List.of(root, fastCatalog, medUser, slowPricing));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        // Sum of all raw durations = 200 + 40 + 70 + 160 = 470ms, but critical path MUST equal 200ms
        assertThat(response.criticalPathDurationMs()).isEqualTo(200L);
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::spanId)
                .containsExactly("s-root", "s-price");
        assertThat(response.criticalPathSpans().get(0).criticalContributionMs()).isEqualTo(40L);
        assertThat(response.criticalPathSpans().get(1).criticalContributionMs()).isEqualTo(160L);
        assertThat(response.slowestService()).isEqualTo("pricing-service");
        assertThat(response.slowestOperation()).isEqualTo("computeQuotes");
        assertThat(response.parallelSpanIds()).containsExactlyInAnyOrder("s-cat", "s-user", "s-price");

        BottleneckAnalysisResponse bottlenecks = service.analyzeBottlenecks(traceId);
        // Fast shadowed siblings: 40ms + 70ms = 110ms
        assertThat(bottlenecks.parallelWorkShadowedMs()).isEqualTo(110L);
        assertThat(bottlenecks.primaryBottleneck().operationName()).isEqualTo("computeQuotes");
        assertThat(bottlenecks.primaryBottleneck().severity()).isEqualTo("CRITICAL");
    }

    @Test
    @DisplayName("Nested multi-level spans isolate inner database query as true bottleneck")
    void nestedSpansIsolateInnerBottleneck() {
        String traceId = "nested-trace-003";
        TraceEntity trace = trace(traceId, "gateway", 300L);
        SpanEntity gateway = span("s1", null, traceId, "gateway", "GET /report", 0, 300, 300L);
        SpanEntity reportSvc = span("s2", "s1", traceId, "report-service", "buildReport", 15, 285, 270L);
        SpanEntity dbQuery = span("s3", "s2", traceId, "postgres-db", "SELECT analytics_rollup", 25, 265, 240L);

        mockTraceAndSpans(traceId, trace, List.of(gateway, reportSvc, dbQuery));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathDurationMs()).isEqualTo(300L);
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::criticalContributionMs)
                .containsExactly(30L, 30L, 240L);
        assertThat(response.slowestService()).isEqualTo("postgres-db");
        assertThat(response.slowestOperation()).isEqualTo("SELECT analytics_rollup");
        assertThat(response.bottleneckDurationMs()).isEqualTo(240L);
        assertThat(response.latencyContributionPercentage()).isEqualTo(80.0);
    }

    @Test
    @DisplayName("Multiple child spans combining sequential phases and parallel fan-out resolve accurately")
    void multipleMixedSequentialAndParallelChildren() {
        String traceId = "mixed-trace-004";
        TraceEntity trace = trace(traceId, "checkout-bff", 250L);
        SpanEntity root = span("s-root", null, traceId, "checkout-bff", "POST /place-order", 0, 250, 250L);
        // Phase 1 sequential: [10..50]
        SpanEntity auth = span("s-auth", "s-root", traceId, "auth-service", "checkSession", 10, 50, 40L);
        // Phase 2 parallel fan-out: [60..110] and [60..200] (equal end tie-breaker check with another at 200)
        SpanEntity fraudFast = span("s-fraud", "s-root", traceId, "fraud-service", "scoreRisk", 60, 110, 50L);
        SpanEntity payment = span("s-pay", "s-root", traceId, "payment-service", "captureFunds", 60, 200, 140L);
        SpanEntity loyaltyTieEnd = span("s-loy", "s-root", traceId, "loyalty-service", "accruePoints", 140, 200, 60L);
        // Phase 3 sequential after join: [210..240]
        SpanEntity notify = span("s-notify", "s-root", traceId, "notification-service", "sendReceipt", 210, 240, 30L);

        mockTraceAndSpans(traceId, trace, List.of(root, auth, fraudFast, payment, loyaltyTieEnd, notify));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathDurationMs()).isEqualTo(250L);
        // payment (140ms) beats loyalty (60ms) on exact end=200 tie, and shadows fraudFast (50ms)
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::spanId)
                .containsExactly("s-root", "s-auth", "s-pay", "s-notify");
        assertThat(response.slowestService()).isEqualTo("payment-service");
        assertThat(response.bottleneckDurationMs()).isEqualTo(140L);
    }

    @Test
    @DisplayName("Missing parent spans preserve orphaned subtree and emit explicit diagnostic warnings")
    void missingParentSpanPreservesSubtreeWithWarning() {
        String traceId = "orphan-trace-005";
        TraceEntity trace = trace(traceId, "order-service", 150L);
        SpanEntity orphan = span("s-orphan", "missing-root-99", traceId, "order-service", "processOrder", 0, 150, 150L);
        SpanEntity child = span("s-child", "s-orphan", traceId, "inventory-service", "reserve", 20, 120, 100L);

        mockTraceAndSpans(traceId, trace, List.of(orphan, child));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathDurationMs()).isEqualTo(150L);
        assertThat(response.criticalPathSpans())
                .extracting(CriticalSpanDto::spanId)
                .containsExactly("s-orphan", "s-child");
        assertThat(response.criticalPathSpans().get(0).orphan()).isTrue();
        assertThat(response.slowestService()).isEqualTo("inventory-service");
        assertThat(response.analysisWarnings())
                .anyMatch(w -> w.contains("missing parent span 'missing-root-99'"));
    }

    @Test
    @DisplayName("Invalid timestamps, inverted intervals, and negative durations are flagged and safely recovered")
    void invalidTimestampsAndDurationsHandledWithoutDiscarding() {
        String traceId = "invalid-ts-006";
        TraceEntity trace = trace(traceId, "billing-service", 120L);
        SpanEntity nullEnd = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("s-null-end")
                .parentSpanId(null)
                .traceId(traceId)
                .serviceName("billing-service")
                .operationName("generateBill")
                .startTime(t0)
                .endTime(null)
                .durationMs(120L)
                .build();
        SpanEntity negativeDurAndInverted = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("s-bad-dur")
                .parentSpanId("s-null-end")
                .traceId(traceId)
                .serviceName("tax-service")
                .operationName("computeTax")
                .startTime(t0.plusMillis(50))
                .endTime(t0.plusMillis(10)) // inverted
                .durationMs(-10L)
                .build();

        mockTraceAndSpans(traceId, trace, List.of(nullEnd, negativeDurAndInverted));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathDurationMs()).isEqualTo(120L);
        assertThat(response.analysisWarnings())
                .anyMatch(w -> w.contains("incomplete timestamps (endTime is null)"))
                .anyMatch(w -> w.contains("invalid durationMs (-10)"))
                .anyMatch(w -> w.contains("inverted timestamps"));
    }

    @Test
    @DisplayName("Duplicate span IDs and circular parent-child references are preserved and broken cleanly")
    void duplicateSpanIdsAndCircularRelationships() {
        String traceId = "dup-cycle-007";
        TraceEntity trace = trace(traceId, "svc-a", 100L);
        SpanEntity a = span("s-a", "s-b", traceId, "svc-a", "opA", 0, 100, 100L);
        SpanEntity b = span("s-b", "s-a", traceId, "svc-b", "opB", 20, 80, 60L);
        SpanEntity dupA = span("s-a", null, traceId, "svc-a", "opA-retry", 5, 95, 90L);

        mockTraceAndSpans(traceId, trace, List.of(a, b, dupA));

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathSpans()).isNotEmpty();
        assertThat(response.analysisWarnings())
                .anyMatch(w -> w.contains("Duplicate spanId 's-a'"))
                .anyMatch(w -> w.contains("Circular relationship detected"));
    }

    @Test
    @DisplayName("Empty traces and missing trace IDs return clean warnings or 404/400")
    void emptyTracesAndMissingTraceId() {
        String emptyTraceId = "empty-trace-008";
        TraceEntity emptyTrace = trace(emptyTraceId, "gateway", 0L);
        mockTraceAndSpans(emptyTraceId, emptyTrace, List.of());

        CriticalPathResponse emptyResponse = service.analyzeCriticalPath(emptyTraceId);
        assertThat(emptyResponse.totalTraceDurationMs()).isZero();
        assertThat(emptyResponse.criticalPathDurationMs()).isZero();
        assertThat(emptyResponse.criticalPathSpans()).isEmpty();
        assertThat(emptyResponse.slowestService()).isNull();
        assertThat(emptyResponse.slowestOperation()).isNull();
        assertThat(emptyResponse.analysisWarnings()).anyMatch(w -> w.contains("contains no spans"));

        when(traceRepository.findByTraceId("unknown-trace")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.analyzeCriticalPath("unknown-trace"))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> service.analyzeCriticalPath("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Large trace graph (1,200+ nested and parallel spans) completes without stack overflow or double counting")
    void largeTraceGraphPerformanceAndAccuracy() {
        String traceId = "large-trace-009";
        // Build a 1,000-deep sequential chain inside [0..2000], plus 200 concurrent parallel leaf siblings [10..500]
        List<SpanEntity> spans = new ArrayList<>(1205);
        spans.add(span("n-0", null, traceId, "svc-0", "op-0", 0, 2000, 2000L));

        // Sequential nested chain n-0 -> n-1 -> ... -> n-999, each shrinking by 1ms on both ends -> innermost n-999 = [1000..1000]?
        // Better: shrink only left by 1ms each step for first 500 -> n-500 runs [500..1999] (duration 1499ms),
        // then chain n-500 -> n-999 where n-999 runs [999..1500] (501ms bottleneck!)
        for (int i = 1; i < 1000; i++) {
            long start = i;
            long end = 2000L - (i >= 500 ? (i - 499) : 0L);
            spans.add(span("n-" + i, "n-" + (i - 1), traceId, "svc-" + (i % 10), "op-" + i, start, end, end - start));
        }

        // Attach 250 parallel siblings directly under n-0 that all overlap within [10..400]
        for (int p = 0; p < 250; p++) {
            spans.add(span("par-" + p, "n-0", traceId, "parallel-svc", "worker-" + p, 10 + (p % 20), 400, 390 - (p % 20)));
        }

        TraceEntity trace = trace(traceId, "svc-0", 2000L);
        mockTraceAndSpans(traceId, trace, spans);

        CriticalPathResponse response = service.analyzeCriticalPath(traceId);

        assertThat(response.criticalPathDurationMs()).isEqualTo(2000L);
        assertThat(response.criticalPathSpans()).hasSize(1000);
        assertThat(response.parallelSpanIds()).hasSize(251); // n-1 + 250 parallel workers overlap under n-0
        assertThat(response.slowestOperation()).isEqualTo("op-999");
        // Check exact innermost n-999 window: start=999, end=2000-(999-499)=1500 -> 501ms!
        assertThat(response.bottleneckDurationMs()).isEqualTo(501L);
    }

    private void mockTraceAndSpans(String traceId, TraceEntity trace, List<SpanEntity> spans) {
        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(spans);
    }

    private TraceEntity trace(String traceId, String serviceName, long durationMs) {
        return TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName(serviceName)
                .endpoint("/v1/test")
                .httpMethod("GET")
                .statusCode(200)
                .durationMs(durationMs)
                .timestamp(t0)
                .build();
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
                .id(UUID.randomUUID())
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .traceId(traceId)
                .serviceName(serviceName)
                .operationName(operationName)
                .startTime(t0.plusMillis(startOffsetMs))
                .endTime(t0.plusMillis(endOffsetMs))
                .durationMs(durationMs)
                .status("OK")
                .build();
    }
}
