package com.tracenest.analysis.service;

import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.dto.TraceComparisonResponse;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.model.ExecutionMode;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceComparisonServiceUnitTest {

    @Mock
    private TraceRepository traceRepository;

    @Mock
    private SpanRepository spanRepository;

    @Mock
    private TraceAnalysisService traceAnalysisService;

    @Mock
    private CriticalPathAnalysisService criticalPathAnalysisService;

    @InjectMocks
    private TraceComparisonService comparisonService;

    @Test
    @DisplayName("Rejects blank or invalid trace IDs with IllegalArgumentException")
    void rejectsInvalidTraceIds() {
        assertThatThrownBy(() -> comparisonService.compareTraces("   ", "trace-b"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("traceA");

        assertThatThrownBy(() -> comparisonService.compareTraces("trace-a", "bad trace\tid"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid characters");
    }

    @Test
    @DisplayName("Throws ResourceNotFoundException when either trace does not exist")
    void throwsNotFoundWhenTraceMissing() {
        when(traceRepository.findByTraceId("missing-a")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> comparisonService.compareTraces("missing-a", "trace-b"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("missing-a");
    }

    @Test
    @DisplayName("Loads spans once per trace and uses consistent critical-path attribution across summary and table")
    void detectsRegressionWithConsistentMetricsAndSingleSpanLoad() {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");

        TraceEntity traceA = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId("trace-fast-a")
                .serviceName("order-service")
                .endpoint("/api/v1/orders")
                .httpMethod("POST")
                .statusCode(201)
                .durationMs(120L)
                .timestamp(now)
                .build();

        SpanEntity spanA1 = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("a1")
                .traceId("trace-fast-a")
                .serviceName("order-service")
                .operationName("POST /orders")
                .startTime(now)
                .endTime(now.plusMillis(120))
                .durationMs(120L)
                .status("OK")
                .build();
        SpanEntity spanA2 = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("a2")
                .parentSpanId("a1")
                .traceId("trace-fast-a")
                .serviceName("payment-service")
                .operationName("POST /charge")
                .startTime(now.plusMillis(20))
                .endTime(now.plusMillis(90))
                .durationMs(70L)
                .status("OK")
                .build();

        TraceEntity traceB = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId("trace-slow-b")
                .serviceName("order-service")
                .endpoint("/api/v1/orders")
                .httpMethod("POST")
                .statusCode(504)
                .durationMs(1200L)
                .timestamp(now.plusSeconds(10))
                .build();

        SpanEntity spanB1 = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("b1")
                .traceId("trace-slow-b")
                .serviceName("order-service")
                .operationName("POST /orders")
                .startTime(now.plusSeconds(10))
                .endTime(now.plusSeconds(10).plusMillis(1200))
                .durationMs(1200L)
                .status("ERROR")
                .errorMessage("Upstream payment timeout")
                .build();
        SpanEntity spanB2 = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("b2")
                .parentSpanId("b1")
                .traceId("trace-slow-b")
                .serviceName("payment-service")
                .operationName("POST /charge")
                .startTime(now.plusSeconds(10).plusMillis(20))
                .endTime(now.plusSeconds(10).plusMillis(1170))
                .durationMs(1150L)
                .status("ERROR")
                .errorMessage("Payment gateway timeout after 1150ms")
                .build();

        List<SpanEntity> spansA = List.of(spanA1, spanA2);
        List<SpanEntity> spansB = List.of(spanB1, spanB2);

        when(traceRepository.findByTraceId("trace-fast-a")).thenReturn(Optional.of(traceA));
        when(traceRepository.findByTraceId("trace-slow-b")).thenReturn(Optional.of(traceB));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("trace-fast-a")).thenReturn(spansA);
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("trace-slow-b")).thenReturn(spansB);

        when(traceAnalysisService.analyzeTrace(traceA, spansA)).thenReturn(new TraceAnalysisResponse(
                "trace-fast-a", "order-service", "/api/v1/orders", "POST", 201, false,
                now, 120L, 2, 95.0, 70L, 120L, null, "order-service",
                Map.of("order-service", 120L, "payment-service", 70L), 0L, 0.0, Map.of(),
                true, 1, List.of(), List.of(), List.of(), List.of(), List.of()
        ));
        when(traceAnalysisService.analyzeTrace(traceB, spansB)).thenReturn(new TraceAnalysisResponse(
                "trace-slow-b", "order-service", "/api/v1/orders", "POST", 504, true,
                now.plusSeconds(10), 1200L, 2, 1175.0, 1150L, 1200L, null, "payment-service",
                Map.of("order-service", 1200L, "payment-service", 1150L), 2L, 100.0, Map.of("payment-service", 1L),
                true, 1, List.of(), List.of(), List.of(), List.of(), List.of()
        ));

        when(criticalPathAnalysisService.analyzeCriticalPath(traceA, spansA)).thenReturn(new CriticalPathResponse(
                "trace-fast-a", 120L, 120L,
                List.of(new CriticalSpanDto("a1", null, "order-service", "POST /orders",
                        now, now.plusMillis(120), 120L, 50L, 41.7, ExecutionMode.SEQUENTIAL, 0, false, List.of())),
                "order-service", "POST /orders", 50L, 41.7, List.of(), List.of("a1"), List.of(),
                Map.of("order-service", 50L, "payment-service", 70L)
        ));
        when(criticalPathAnalysisService.analyzeCriticalPath(traceB, spansB)).thenReturn(new CriticalPathResponse(
                "trace-slow-b", 1200L, 1200L,
                List.of(new CriticalSpanDto("b2", "b1", "payment-service", "POST /charge",
                        now.plusSeconds(10).plusMillis(20), now.plusSeconds(10).plusMillis(1170),
                        1150L, 1150L, 95.8, ExecutionMode.SEQUENTIAL, 1, false, List.of())),
                "payment-service", "POST /charge", 1150L, 95.8, List.of(), List.of("b2"), List.of(),
                Map.of("order-service", 50L, "payment-service", 1150L)
        ));

        TraceComparisonResponse result = comparisonService.compareTraces("trace-fast-a", "trace-slow-b");

        // Verify spans were queried only ONCE per trace
        verify(spanRepository, times(1)).findByTraceIdOrderByStartTimeAsc("trace-fast-a");
        verify(spanRepository, times(1)).findByTraceIdOrderByStartTimeAsc("trace-slow-b");

        assertThat(result.attributionMetric()).isEqualTo("critical-path ms");
        assertThat(result.parallelSpanNote()).contains("overlapping parallel spans");
        assertThat(result.durationComparison().deltaMs()).isEqualTo(1080L);
        assertThat(result.durationComparison().verdict()).isEqualTo("REGRESSION");
        assertThat(result.failedSpanComparison().delta()).isEqualTo(2L);
        assertThat(result.criticalPathComparison().bottleneckShifted()).isTrue();
        assertThat(result.criticalPathComparison().traceBBottleneckService()).isEqualTo("payment-service");

        // Critical-path attribution isolates payment-service (+1080 critical-path ms) cleanly
        assertThat(result.latencyRegressionContributors()).hasSize(1);
        var top = result.latencyRegressionContributors().get(0);
        assertThat(top.serviceName()).isEqualTo("payment-service");
        assertThat(top.attributedDeltaMs()).isEqualTo(1080L);
        assertThat(top.attributionSharePct()).isEqualTo(100.0);
        assertThat(top.attributionMetric()).isEqualTo("critical-path ms");

        assertThat(result.errorComparison().newErrorMessages())
                .contains("Payment gateway timeout after 1150ms", "Upstream payment timeout");

        assertThat(result.insights().verdict()).isEqualTo("REGRESSION");
        assertThat(result.insights().confidence()).isEqualTo("HIGH");
        assertThat(result.insights().headline()).contains("payment-service").contains("1080 critical-path ms");
        assertThat(result.insights().summaryNarrative()).contains("1080 ms");
        assertThat(result.insights().evidenceItems()).isNotEmpty();
        assertThat(result.insights().limitations()).isEmpty();
    }

    @Test
    @DisplayName("Falls back to total span time attribution and records limitations when spans are empty")
    void recordsLimitationsWhenSpanEvidenceIsMissing() {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");

        TraceEntity traceA = TraceEntity.builder()
                .id(UUID.randomUUID()).traceId("empty-a").serviceName("svc-a")
                .endpoint("/ping").httpMethod("GET").statusCode(200).durationMs(10L).timestamp(now).build();
        TraceEntity traceB = TraceEntity.builder()
                .id(UUID.randomUUID()).traceId("empty-b").serviceName("svc-a")
                .endpoint("/ping").httpMethod("GET").statusCode(500).durationMs(50L).timestamp(now).build();

        List<SpanEntity> emptySpans = List.of();
        when(traceRepository.findByTraceId("empty-a")).thenReturn(Optional.of(traceA));
        when(traceRepository.findByTraceId("empty-b")).thenReturn(Optional.of(traceB));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("empty-a")).thenReturn(emptySpans);
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("empty-b")).thenReturn(emptySpans);

        when(traceAnalysisService.analyzeTrace(traceA, emptySpans)).thenReturn(new TraceAnalysisResponse(
                "empty-a", "svc-a", "/ping", "GET", 200, false, now, 10L, 0,
                0, 0, 0, null, null, Map.of(), 0L, 0.0, Map.of(), false, 0,
                List.of(), List.of(), List.of(), List.of(), List.of()
        ));
        when(traceAnalysisService.analyzeTrace(traceB, emptySpans)).thenReturn(new TraceAnalysisResponse(
                "empty-b", "svc-a", "/ping", "GET", 500, true, now, 50L, 0,
                0, 0, 0, null, null, Map.of(), 0L, 0.0, Map.of(), false, 0,
                List.of(), List.of(), List.of(), List.of(), List.of()
        ));
        when(criticalPathAnalysisService.analyzeCriticalPath(traceA, emptySpans)).thenReturn(new CriticalPathResponse(
                "empty-a", 10L, 0L, List.of(), null, null, 0L, 0.0, List.of(), List.of(), List.of(), Map.of()
        ));
        when(criticalPathAnalysisService.analyzeCriticalPath(traceB, emptySpans)).thenReturn(new CriticalPathResponse(
                "empty-b", 50L, 0L, List.of(), null, null, 0L, 0.0, List.of(), List.of(), List.of(), Map.of()
        ));

        TraceComparisonResponse result = comparisonService.compareTraces("empty-a", "empty-b");

        assertThat(result.attributionMetric()).isEqualTo("total span time ms");
        assertThat(result.insights().confidence()).isEqualTo("LIMITED");
        assertThat(result.insights().limitations())
                .anyMatch(msg -> msg.contains("0 persisted spans"))
                .anyMatch(msg -> msg.contains("without detailed span errorMessage strings"));
    }
}
