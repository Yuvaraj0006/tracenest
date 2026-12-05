package com.tracenest.tracing;

import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import com.tracenest.tracing.collector.TraceRetrievalService;
import com.tracenest.tracing.model.TraceDetailResponse;
import com.tracenest.tracing.model.TraceSummaryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TraceRetrievalServiceTest {

    @Mock
    private TraceRepository traceRepository;

    @Mock
    private SpanRepository spanRepository;

    @InjectMocks
    private TraceRetrievalService traceRetrievalService;

    private TraceEntity sampleTrace;
    private SpanEntity sampleSpan;

    @BeforeEach
    void setUp() {
        UUID traceUuid = UUID.randomUUID();
        sampleTrace = TraceEntity.builder()
                .id(traceUuid)
                .traceId("trace-1234567890abcdef")
                .serviceName("order-service")
                .endpoint("/api/v1/orders")
                .httpMethod("POST")
                .statusCode(201)
                .durationMs(120L)
                .timestamp(Instant.now())
                .build();

        sampleSpan = SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId("span-1111222233334444")
                .parentSpanId(null)
                .traceId("trace-1234567890abcdef")
                .serviceName("order-service")
                .operationName("POST /api/v1/orders")
                .startTime(Instant.now())
                .endTime(Instant.now().plusMillis(120))
                .durationMs(120L)
                .build();
    }

    @Test
    @DisplayName("getTraces returns paginated trace summaries")
    void getTracesReturnsPage() {
        PageRequest pageRequest = PageRequest.of(0, 10);
        when(traceRepository.findAll(pageRequest)).thenReturn(new PageImpl<>(List.of(sampleTrace)));

        Page<TraceSummaryResponse> result = traceRetrievalService.getTraces(pageRequest);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).traceId()).isEqualTo("trace-1234567890abcdef");
    }

    @Test
    @DisplayName("getTraceByTraceId returns trace with associated spans")
    void getTraceByTraceIdSuccess() {
        when(traceRepository.findByTraceId("trace-1234567890abcdef")).thenReturn(Optional.of(sampleTrace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("trace-1234567890abcdef")).thenReturn(List.of(sampleSpan));

        TraceDetailResponse detail = traceRetrievalService.getTraceByTraceId("trace-1234567890abcdef");

        assertThat(detail.traceId()).isEqualTo("trace-1234567890abcdef");
        assertThat(detail.spans()).hasSize(1);
        assertThat(detail.spans().get(0).spanId()).isEqualTo("span-1111222233334444");
    }

    @Test
    @DisplayName("getTraceByTraceId throws ResourceNotFoundException when trace missing")
    void getTraceByTraceIdNotFound() {
        when(traceRepository.findByTraceId("non-existent")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> traceRetrievalService.getTraceByTraceId("non-existent"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("non-existent");
    }

    @Test
    @DisplayName("getSpansByTraceId returns flat ordered spans list")
    void getSpansByTraceIdSuccess() {
        when(traceRepository.findByTraceId("trace-1234567890abcdef")).thenReturn(Optional.of(sampleTrace));
        when(spanRepository.findByTraceIdOrderByStartTimeAsc("trace-1234567890abcdef")).thenReturn(List.of(sampleSpan));

        var spans = traceRetrievalService.getSpansByTraceId("trace-1234567890abcdef");

        assertThat(spans).hasSize(1);
        assertThat(spans.get(0).spanId()).isEqualTo("span-1111222233334444");
    }

    @Test
    @DisplayName("getSpansByTraceId throws ResourceNotFoundException when trace missing")
    void getSpansByTraceIdNotFound() {
        when(traceRepository.findByTraceId("non-existent")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> traceRetrievalService.getSpansByTraceId("non-existent"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("non-existent");
    }
}
