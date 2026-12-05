package com.tracenest.criticalpath.controller;

import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.dto.CriticalSpanDto;
import com.tracenest.criticalpath.model.ExecutionMode;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import com.tracenest.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CriticalPathController.class)
class CriticalPathControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CriticalPathAnalysisService criticalPathAnalysisService;

    @Test
    @DisplayName("GET /v1/analysis/traces/{traceId}/critical-path returns 200")
    void getCriticalPathReturns200() throws Exception {
        CriticalSpanDto spanDto = new CriticalSpanDto(
                "s-pay", "s-root", "payment-service", "authorize",
                Instant.now(), Instant.now().plusMillis(180),
                180L, 180L, 90.0, ExecutionMode.PARALLEL, 1, false, List.of("s-cat")
        );
        CriticalPathResponse response = new CriticalPathResponse(
                "t-100", 200L, 200L, List.of(spanDto),
                "payment-service", "authorize", 180L, 90.0,
                List.of(), List.of("s-root"), List.of("s-pay", "s-cat"),
                Map.of("payment-service", 180L, "gateway", 20L)
        );

        when(criticalPathAnalysisService.analyzeCriticalPath("t-100")).thenReturn(response);

        mockMvc.perform(get("/v1/analysis/traces/t-100/critical-path"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("t-100"))
                .andExpect(jsonPath("$.criticalPathDurationMs").value(200))
                .andExpect(jsonPath("$.slowestService").value("payment-service"))
                .andExpect(jsonPath("$.slowestOperation").value("authorize"))
                .andExpect(jsonPath("$.bottleneckDurationMs").value(180))
                .andExpect(jsonPath("$.latencyContributionPercentage").value(90.0));
    }

    @Test
    @DisplayName("GET /v1/analysis/traces/{traceId}/critical-path returns 404 when trace missing")
    void getCriticalPathReturns404() throws Exception {
        when(criticalPathAnalysisService.analyzeCriticalPath("missing"))
                .thenThrow(new ResourceNotFoundException("Trace with ID 'missing' not found"));

        mockMvc.perform(get("/v1/analysis/traces/missing/critical-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /v1/analysis/traces/{traceId}/bottlenecks returns 200 with ranked bottlenecks")
    void getBottlenecksReturns200() throws Exception {
        BottleneckAnalysisResponse.BottleneckItem primary = new BottleneckAnalysisResponse.BottleneckItem(
                "s-db", "postgres-db", "SELECT orders", 150L, 150L, 75.0, "CRITICAL", ExecutionMode.SEQUENTIAL
        );
        BottleneckAnalysisResponse response = new BottleneckAnalysisResponse(
                "t-100", 200L, 200L, primary, List.of(primary),
                List.of(new BottleneckAnalysisResponse.ServiceBottleneck("postgres-db", 150L, 75.0, 1)),
                List.of("s-root", "s-db"), List.of(), 0L, List.of()
        );

        when(criticalPathAnalysisService.analyzeBottlenecks("t-100")).thenReturn(response);

        mockMvc.perform(get("/v1/analysis/traces/t-100/bottlenecks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("t-100"))
                .andExpect(jsonPath("$.primaryBottleneck.serviceName").value("postgres-db"))
                .andExpect(jsonPath("$.primaryBottleneck.severity").value("CRITICAL"))
                .andExpect(jsonPath("$.serviceBottlenecks[0].criticalLatencyMs").value(150));
    }
}
