package com.tracenest.analysis.controller;

import com.tracenest.analysis.dto.ErrorAnalysisResponse;
import com.tracenest.analysis.dto.ServicePerformanceResponse;
import com.tracenest.analysis.dto.SpanAnalysisResponse;
import com.tracenest.analysis.dto.TraceAnalysisResponse;
import com.tracenest.analysis.service.TraceAnalysisService;
import com.tracenest.exception.ResourceNotFoundException;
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
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalysisController.class)
class AnalysisControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private TraceAnalysisService traceAnalysisService;

    @Test
    @DisplayName("GET /v1/analysis/traces/{traceId} returns 200 with trace analysis")
    void analyzeTraceReturns200() throws Exception {
        SpanAnalysisResponse span = new SpanAnalysisResponse(
                UUID.randomUUID(), "s-1", null, "trace-123", "payment-service",
                "POST /pay", Instant.now(), Instant.now().plusMillis(150), 150L,
                "OK", false, 100.0, false
        );
        TraceAnalysisResponse response = new TraceAnalysisResponse(
                "trace-123", "payment-service", "/pay", "POST", 200, false,
                Instant.now(), 150L, 1, 150.0, 150L, 150L, span, "payment-service",
                Map.of("payment-service", 150L), 0L, 0.0, Map.of(), true, 0,
                List.of(), List.of(), List.of(), List.of(span), List.of()
        );

        when(traceAnalysisService.analyzeTrace("trace-123")).thenReturn(response);

        mockMvc.perform(get("/v1/analysis/traces/trace-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("trace-123"))
                .andExpect(jsonPath("$.slowestService").value("payment-service"))
                .andExpect(jsonPath("$.traceComplete").value(true));
    }

    @Test
    @DisplayName("GET /v1/analysis/traces/{traceId} returns 404 when trace is missing")
    void analyzeTraceReturns404() throws Exception {
        when(traceAnalysisService.analyzeTrace("missing-id"))
                .thenThrow(new ResourceNotFoundException("Trace with ID 'missing-id' not found"));

        mockMvc.perform(get("/v1/analysis/traces/missing-id"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /v1/analysis/services returns 200 with service performance stats")
    void analyzeServicesReturns200() throws Exception {
        ServicePerformanceResponse stat = new ServicePerformanceResponse(
                "order-service", "ACTIVE", 12L, 88.5, 15L, 240L, 1L, 8.33
        );
        when(traceAnalysisService.analyzeServicesPerformance()).thenReturn(List.of(stat));

        mockMvc.perform(get("/v1/analysis/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].serviceName").value("order-service"))
                .andExpect(jsonPath("$[0].totalRequests").value(12))
                .andExpect(jsonPath("$[0].errorPercentage").value(8.33));
    }

    @Test
    @DisplayName("GET /v1/analysis/slow-spans returns paginated slow spans and validates sort fields")
    void getSlowSpansReturns200AndValidatesSort() throws Exception {
        SpanAnalysisResponse slow = new SpanAnalysisResponse(
                UUID.randomUUID(), "s-slow", "s-root", "t-1", "billing-service",
                "generateInvoice", Instant.now(), Instant.now().plusMillis(820), 820L,
                "OK", false, 0.0, false
        );
        when(traceAnalysisService.getSlowestSpans(any(Pageable.class), isNull()))
                .thenReturn(new PageImpl<>(List.of(slow)));

        mockMvc.perform(get("/v1/analysis/slow-spans?page=0&size=5&sortBy=durationMs&sortDir=desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].spanId").value("s-slow"))
                .andExpect(jsonPath("$.content[0].durationMs").value(820));

        mockMvc.perform(get("/v1/analysis/slow-spans?sortBy=unknownField"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("GET /v1/analysis/errors returns 200 with global and per-service error statistics")
    void analyzeErrorsReturns200() throws Exception {
        ErrorAnalysisResponse response = new ErrorAnalysisResponse(
                10L, 2L, 20.0, 25L, 3L, 12.0,
                List.of(new ErrorAnalysisResponse.ServiceErrorSummary("payment-service", 5L, 2L, 40.0, 10L, 3L, 30.0)),
                List.of(), List.of()
        );
        when(traceAnalysisService.analyzeErrors(anyInt())).thenReturn(response);

        mockMvc.perform(get("/v1/analysis/errors?limit=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTraces").value(10))
                .andExpect(jsonPath("$.failedTraceCount").value(2))
                .andExpect(jsonPath("$.traceErrorPercentage").value(20.0))
                .andExpect(jsonPath("$.serviceErrors[0].serviceName").value("payment-service"));
    }
}
