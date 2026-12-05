package com.tracenest.controller;

import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.tracing.collector.TraceRetrievalService;
import com.tracenest.tracing.model.SpanResponse;
import com.tracenest.tracing.model.TraceDetailResponse;
import com.tracenest.tracing.model.TraceSummaryResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TraceController.class)
class TraceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private TraceRetrievalService traceRetrievalService;

    @Test
    @DisplayName("GET /v1/traces returns 200 with paginated traces")
    void getAllTracesReturns200() throws Exception {
        TraceSummaryResponse summary = new TraceSummaryResponse(
                UUID.randomUUID(), "t-123", "order-service", "/api/v1/orders", "GET", 200, 45L, Instant.now(), 2
        );
        when(traceRetrievalService.getTraces(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary)));

        mockMvc.perform(get("/v1/traces?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].traceId").value("t-123"))
                .andExpect(jsonPath("$.content[0].serviceName").value("order-service"));
    }

    @Test
    @DisplayName("GET /v1/traces/{traceId} returns 200 when found")
    void getTraceByIdReturns200() throws Exception {
        SpanResponse span = new SpanResponse(
                UUID.randomUUID(), "s-01", null, "t-123", "order-service", "GET /api/v1/orders",
                Instant.now(), Instant.now().plusMillis(45), 45L
        );
        TraceDetailResponse detail = new TraceDetailResponse(
                UUID.randomUUID(), "t-123", "order-service", "/api/v1/orders", "GET", 200, 45L,
                Instant.now(), List.of(span)
        );

        when(traceRetrievalService.getTraceByTraceId("t-123")).thenReturn(detail);

        mockMvc.perform(get("/v1/traces/t-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("t-123"))
                .andExpect(jsonPath("$.spans[0].spanId").value("s-01"));
    }

    @Test
    @DisplayName("GET /v1/traces/{traceId} returns 404 when not found")
    void getTraceByIdReturns404() throws Exception {
        when(traceRetrievalService.getTraceByTraceId("missing-trace"))
                .thenThrow(new ResourceNotFoundException("Trace with ID 'missing-trace' not found"));

        mockMvc.perform(get("/v1/traces/missing-trace"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /v1/traces/{traceId}/spans returns 200 with flat spans list")
    void getTraceSpansReturns200() throws Exception {
        SpanResponse span = new SpanResponse(
                UUID.randomUUID(), "s-01", null, "t-123", "order-service", "GET /api/v1/orders",
                Instant.now(), Instant.now().plusMillis(45), 45L
        );

        when(traceRetrievalService.getSpansByTraceId("t-123")).thenReturn(List.of(span));

        mockMvc.perform(get("/v1/traces/t-123/spans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].spanId").value("s-01"))
                .andExpect(jsonPath("$[0].traceId").value("t-123"));
    }

    @Test
    @DisplayName("GET /v1/traces/{traceId}/spans returns 404 when trace not found")
    void getTraceSpansReturns404() throws Exception {
        when(traceRetrievalService.getSpansByTraceId("missing-trace"))
                .thenThrow(new ResourceNotFoundException("Trace with ID 'missing-trace' not found"));

        mockMvc.perform(get("/v1/traces/missing-trace/spans"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }
}
