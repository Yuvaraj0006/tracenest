package com.tracenest.analysis;

import com.tracenest.analysis.analyzer.ErrorAnalyzer;
import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.analysis.analyzer.TraceHierarchyAnalyzer;
import com.tracenest.analysis.dto.ErrorAnalysisResponse;
import com.tracenest.analysis.dto.ServicePerformanceResponse;
import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.model.*;
import com.tracenest.analysis.service.TraceAnalysisService;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceAnalysisEngineUnitTest {

    @Mock
    private TraceRepository traceRepository;

    @Mock
    private SpanRepository spanRepository;

    @Mock
    private ServiceRepository serviceRepository;

    private ExecutionTimeAnalyzer executionTimeAnalyzer;
    private ErrorAnalyzer errorAnalyzer;
    private TraceHierarchyAnalyzer traceHierarchyAnalyzer;
    private TraceAnalysisService traceAnalysisService;

    private Instant baseTime;

    @BeforeEach
    void setUp() {
        executionTimeAnalyzer = new ExecutionTimeAnalyzer();
        errorAnalyzer = new ErrorAnalyzer();
        traceHierarchyAnalyzer = new TraceHierarchyAnalyzer();
        traceAnalysisService = new TraceAnalysisService(
                traceRepository,
                spanRepository,
                serviceRepository,
                executionTimeAnalyzer,
                errorAnalyzer,
                traceHierarchyAnalyzer
        );
        baseTime = Instant.parse("2026-12-01T10:00:00Z");
    }

    @Test
    @DisplayName("analyzeTrace calculates total duration, slowest span, slowest service, and hierarchy")
    void analyzeTraceSuccessWithHierarchy() {
        String traceId = "trace-full-001";
        TraceEntity trace = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName("api-gateway")
                .endpoint("/api/v1/checkout")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(250L)
                .timestamp(baseTime)
                .build();

        SpanEntity root = span("s-root", null, traceId, "api-gateway", "POST /checkout", 0, 250, 250L, "OK");
        SpanEntity auth = span("s-auth", "s-root", traceId, "auth-service", "verifyToken", 10, 40, 30L, "OK");
        SpanEntity pay = span("s-pay", "s-root", traceId, "payment-service", "chargeCard", 45, 225, 180L, "OK");
        SpanEntity ledger = span("s-ledger", "s-pay", traceId, "payment-service", "writeLedger", 120, 210, 90L, "OK");

        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(List.of(root, auth, pay, ledger));

        TraceAnalysisResponse response = traceAnalysisService.analyzeTrace(traceId);

        assertThat(response.traceId()).isEqualTo(traceId);
        assertThat(response.totalDurationMs()).isEqualTo(250L);
        assertThat(response.spanCount()).isEqualTo(4);
        assertThat(response.averageSpanDurationMs()).isEqualTo(137.5);
        assertThat(response.minSpanDurationMs()).isEqualTo(30L);
        assertThat(response.maxSpanDurationMs()).isEqualTo(250L);
        assertThat(response.slowestSpan().spanId()).isEqualTo("s-root");
        // payment-service cumulative time is 180 + 90 = 270ms > api-gateway 250ms
        assertThat(response.slowestService()).isEqualTo("payment-service");
        assertThat(response.serviceExecutionTimeMs())
                .containsEntry("api-gateway", 250L)
                .containsEntry("auth-service", 30L)
                .containsEntry("payment-service", 270L);

        assertThat(response.failedRequest()).isFalse();
        assertThat(response.errorSpanCount()).isZero();
        assertThat(response.errorPercentage()).isZero();

        assertThat(response.traceComplete()).isTrue();
        assertThat(response.maxDepth()).isEqualTo(2);
        assertThat(response.missingParentSpanIds()).isEmpty();
        assertThat(response.orphanedSpanIds()).isEmpty();
        assertThat(response.spanHierarchy()).hasSize(1);

        SpanHierarchyNode rootNode = response.spanHierarchy().get(0);
        assertThat(rootNode.spanId()).isEqualTo("s-root");
        assertThat(rootNode.children()).hasSize(2);
        assertThat(rootNode.children().get(1).spanId()).isEqualTo("s-pay");
        assertThat(rootNode.children().get(1).children()).hasSize(1);
        assertThat(rootNode.children().get(1).children().get(0).spanId()).isEqualTo("s-ledger");
    }

    @Test
    @DisplayName("analyzeTrace derives trace duration from span timestamps when recorded duration is zero")
    void analyzeTraceComputesDurationFromSpanWindow() {
        String traceId = "trace-window-002";
        TraceEntity trace = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName("order-service")
                .endpoint("/orders")
                .httpMethod("GET")
                .statusCode(200)
                .durationMs(0L)
                .timestamp(baseTime)
                .build();

        SpanEntity s1 = span("s-1", null, traceId, "order-service", "fetchOrder", 0, 120, 120L, "OK");
        SpanEntity s2 = span("s-2", "s-1", traceId, "inventory-service", "checkStock", 80, 320, 240L, "OK");

        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(List.of(s1, s2));

        TraceAnalysisResponse response = traceAnalysisService.analyzeTrace(traceId);

        assertThat(response.totalDurationMs()).isEqualTo(320L);
        assertThat(response.slowestSpan().spanId()).isEqualTo("s-2");
        assertThat(response.slowestService()).isEqualTo("inventory-service");
    }

    @Test
    @DisplayName("analyzeTrace detects missing parent spans, orphaned spans, and error percentages")
    void analyzeTraceDetectsMissingParentAndErrors() {
        String traceId = "trace-broken-003";
        TraceEntity trace = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName("order-service")
                .endpoint("/orders")
                .httpMethod("POST")
                .statusCode(500)
                .durationMs(180L)
                .timestamp(baseTime)
                .build();

        SpanEntity orphan = span("s-child", "missing-parent-999", traceId, "payment-service", "debit", 20, 180, 160L, "ERROR");
        SpanEntity grandChild = span("s-grandchild", "s-child", traceId, "ledger-service", "append", 40, 100, 60L, "OK");

        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(List.of(orphan, grandChild));

        TraceAnalysisResponse response = traceAnalysisService.analyzeTrace(traceId);

        assertThat(response.failedRequest()).isTrue();
        assertThat(response.errorSpanCount()).isEqualTo(1L);
        assertThat(response.errorPercentage()).isEqualTo(50.0);
        assertThat(response.errorsByService()).containsEntry("payment-service", 1L);

        assertThat(response.traceComplete()).isFalse();
        assertThat(response.missingParentSpanIds()).containsExactly("missing-parent-999");
        assertThat(response.orphanedSpanIds()).containsExactly("s-child");
        assertThat(response.relationshipIssues())
                .anyMatch(msg -> msg.contains("missing parent span 'missing-parent-999'"))
                .anyMatch(msg -> msg.contains("No root span found"));
        assertThat(response.spanHierarchy()).hasSize(1);
        assertThat(response.spanHierarchy().get(0).orphan()).isTrue();
        assertThat(response.spanHierarchy().get(0).children()).hasSize(1);
    }

    @Test
    @DisplayName("analyzeTrace handles self-referencing and cyclic parent-child relationships safely")
    void analyzeTraceBreaksCyclesSafely() {
        String traceId = "trace-cycle-004";
        TraceEntity trace = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName("svc-a")
                .endpoint("/cycle")
                .httpMethod("GET")
                .statusCode(200)
                .durationMs(100L)
                .timestamp(baseTime)
                .build();

        SpanEntity spanA = span("s-a", "s-b", traceId, "svc-a", "opA", 0, 50, 50L, "OK");
        SpanEntity spanB = span("s-b", "s-a", traceId, "svc-b", "opB", 10, 40, 30L, "OK");

        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(List.of(spanA, spanB));

        TraceAnalysisResponse response = traceAnalysisService.analyzeTrace(traceId);

        assertThat(response.traceComplete()).isFalse();
        assertThat(response.relationshipIssues()).anyMatch(issue -> issue.contains("Cycle detected"));
        assertThat(response.spanHierarchy()).isNotEmpty();
    }

    @Test
    @DisplayName("analyzeTrace handles trace with zero spans safely without division by zero")
    void analyzeTraceWithEmptySpans() {
        String traceId = "trace-empty-005";
        TraceEntity trace = TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName("gateway")
                .endpoint("/ping")
                .httpMethod("GET")
                .statusCode(200)
                .durationMs(12L)
                .timestamp(baseTime)
                .build();

        when(traceRepository.findByTraceId(traceId)).thenReturn(Optional.of(trace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc(traceId)).thenReturn(List.of());

        TraceAnalysisResponse response = traceAnalysisService.analyzeTrace(traceId);

        assertThat(response.totalDurationMs()).isEqualTo(12L);
        assertThat(response.spanCount()).isZero();
        assertThat(response.averageSpanDurationMs()).isZero();
        assertThat(response.slowestSpan()).isNull();
        assertThat(response.slowestService()).isNull();
        assertThat(response.errorPercentage()).isZero();
        assertThat(response.traceComplete()).isFalse();
        assertThat(response.relationshipIssues()).anyMatch(s -> s.contains("No spans recorded"));
        assertThat(response.spans()).isEmpty();
        assertThat(response.spanHierarchy()).isEmpty();
    }

    @Test
    @DisplayName("analyzeTrace validates blank and nonexistent traceIds")
    void analyzeTraceInvalidAndMissingTraceId() {
        assertThatThrownBy(() -> traceAnalysisService.analyzeTrace("   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");

        when(traceRepository.findByTraceId("does-not-exist")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> traceAnalysisService.analyzeTrace("does-not-exist"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("does-not-exist");
    }

    @Test
    @DisplayName("analyzeServicesPerformance computes averages, min/max, and error rates safely including zero-traffic services")
    void analyzeServicesPerformanceCalculatesMetricsSafely() {
        ServiceEntity orderSvc = ServiceEntity.builder().serviceName("order-service").serviceStatus("ACTIVE").build();
        ServiceEntity idleSvc = ServiceEntity.builder().serviceName("notification-service").serviceStatus("ACTIVE").build();

        when(serviceRepository.findAll(any(Sort.class))).thenReturn(List.of(idleSvc, orderSvc));
        when(traceRepository.aggregateServicePerformance(anyCollection())).thenReturn(List.of(
                new ServiceTraceAggregate("order-service", 4L, 125.555, 40L, 300L, 1L)
        ));

        List<ServicePerformanceResponse> results = traceAnalysisService.analyzeServicesPerformance();

        assertThat(results).hasSize(2);
        ServicePerformanceResponse idle = results.get(0);
        assertThat(idle.serviceName()).isEqualTo("notification-service");
        assertThat(idle.totalRequests()).isZero();
        assertThat(idle.averageResponseTimeMs()).isZero();
        assertThat(idle.errorPercentage()).isZero();

        ServicePerformanceResponse order = results.get(1);
        assertThat(order.serviceName()).isEqualTo("order-service");
        assertThat(order.totalRequests()).isEqualTo(4L);
        assertThat(order.averageResponseTimeMs()).isEqualTo(125.56);
        assertThat(order.minResponseTimeMs()).isEqualTo(40L);
        assertThat(order.maxResponseTimeMs()).isEqualTo(300L);
        assertThat(order.errorCount()).isEqualTo(1L);
        assertThat(order.errorPercentage()).isEqualTo(25.0);
    }

    @Test
    @DisplayName("analyzeServicesPerformance returns empty list immediately when no services registered")
    void analyzeServicesPerformanceEmptyRegistry() {
        when(serviceRepository.findAll(any(Sort.class))).thenReturn(List.of());

        List<ServicePerformanceResponse> results = traceAnalysisService.analyzeServicesPerformance();

        assertThat(results).isEmpty();
        verifyNoInteractions(traceRepository);
    }

    @Test
    @DisplayName("analyzeErrors handles empty database safely without division by zero")
    void analyzeErrorsEmptyDataset() {
        when(traceRepository.getGlobalTraceErrorSummary()).thenReturn(new GlobalTraceErrorAggregate(0L, 0L));
        when(spanRepository.getGlobalSpanErrorSummary()).thenReturn(new GlobalSpanErrorAggregate(0L, 0L));
        when(traceRepository.aggregateAllServiceTraceStats()).thenReturn(List.of());
        when(spanRepository.aggregateSpanErrorsByService()).thenReturn(List.of());
        when(traceRepository.findByStatusCodeGreaterThanEqual(eq(400), any())).thenReturn(Page.empty());
        when(spanRepository.findErrorSpans(any())).thenReturn(Page.empty());

        ErrorAnalysisResponse result = traceAnalysisService.analyzeErrors(10);

        assertThat(result.totalTraces()).isZero();
        assertThat(result.failedTraceCount()).isZero();
        assertThat(result.traceErrorPercentage()).isZero();
        assertThat(result.totalSpans()).isZero();
        assertThat(result.errorSpanCount()).isZero();
        assertThat(result.spanErrorPercentage()).isZero();
        assertThat(result.serviceErrors()).isEmpty();
        assertThat(result.recentFailedTraces()).isEmpty();
        assertThat(result.recentErrorSpans()).isEmpty();
    }

    @Test
    @DisplayName("getSlowestSpans maps paginated spans and rejects negative minDurationMs")
    void getSlowestSpansValidationAndMapping() {
        assertThatThrownBy(() -> traceAnalysisService.getSlowestSpans(PageRequest.of(0, 10), -5L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minDurationMs");

        SpanEntity slowSpan = span("s-slow", null, "t-1", "report-service", "generatePdf", 0, 950, 950L, "OK");
        when(spanRepository.findByDurationMsGreaterThanEqual(eq(500L), any()))
                .thenReturn(new PageImpl<>(List.of(slowSpan)));

        Page<SpanAnalysisResponse> page = traceAnalysisService.getSlowestSpans(PageRequest.of(0, 10), 500L);
        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).durationMs()).isEqualTo(950L);
        assertThat(page.getContent().get(0).error()).isFalse();
    }

    private SpanEntity span(
            String spanId,
            String parentSpanId,
            String traceId,
            String serviceName,
            String operationName,
            long startOffsetMs,
            long endOffsetMs,
            long durationMs,
            String status
    ) {
        return SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .traceId(traceId)
                .serviceName(serviceName)
                .operationName(operationName)
                .startTime(baseTime.plusMillis(startOffsetMs))
                .endTime(baseTime.plusMillis(endOffsetMs))
                .durationMs(durationMs)
                .status(status)
                .build();
    }
}
