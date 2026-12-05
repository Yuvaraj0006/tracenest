package com.tracenest.anomaly.controller;

import com.tracenest.anomaly.dto.AnomalyResponse;
import com.tracenest.anomaly.dto.AnomalySummaryResponse;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.anomaly.service.AnomalyQueryService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnomalyController.class)
class AnomalyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AnomalyQueryService anomalyQueryService;

    @Test
    @DisplayName("GET /v1/anomalies supports pagination and filtering")
    void getAllAnomaliesReturns200() throws Exception {
        UUID id = UUID.randomUUID();
        AnomalyResponse alert = sampleAlert(id, "payment-service", AnomalyType.LATENCY_SPIKE, AnomalySeverity.CRITICAL);

        when(anomalyQueryService.getAnomalies(eq("payment-service"), eq(AnomalySeverity.CRITICAL), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(alert)));

        mockMvc.perform(get("/v1/anomalies?serviceName=payment-service&severity=CRITICAL&page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].anomalyId").value(id.toString()))
                .andExpect(jsonPath("$.content[0].severity").value("CRITICAL"));
    }

    @Test
    @DisplayName("GET /v1/anomalies/{id} returns 200 when found and 404 when missing")
    void getAnomalyByIdFoundAndNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        AnomalyResponse alert = sampleAlert(id, "order-service", AnomalyType.HIGH_ERROR_RATE, AnomalySeverity.HIGH);

        when(anomalyQueryService.getAnomalyById(id)).thenReturn(alert);

        mockMvc.perform(get("/v1/anomalies/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceName").value("order-service"))
                .andExpect(jsonPath("$.anomalyType").value("HIGH_ERROR_RATE"));

        UUID missingId = UUID.randomUUID();
        when(anomalyQueryService.getAnomalyById(missingId))
                .thenThrow(new ResourceNotFoundException("Anomaly with ID '" + missingId + "' not found"));

        mockMvc.perform(get("/v1/anomalies/{id}", missingId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /v1/anomalies/services/{serviceName} returns service-scoped anomalies")
    void getAnomaliesByServiceReturns200() throws Exception {
        UUID id = UUID.randomUUID();
        AnomalyResponse alert = sampleAlert(id, "auth-service", AnomalyType.TRAFFIC_DROP, AnomalySeverity.MEDIUM);

        when(anomalyQueryService.getAnomaliesForService(eq("auth-service"), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(alert)));

        mockMvc.perform(get("/v1/anomalies/services/auth-service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].serviceName").value("auth-service"))
                .andExpect(jsonPath("$.content[0].anomalyType").value("TRAFFIC_DROP"));
    }

    @Test
    @DisplayName("GET /v1/anomalies/summary returns aggregated counts by severity and type")
    void getSummaryReturns200() throws Exception {
        AnomalySummaryResponse summary = new AnomalySummaryResponse(
                4L,
                Map.of(AnomalySeverity.CRITICAL, 1L, AnomalySeverity.HIGH, 2L, AnomalySeverity.MEDIUM, 1L, AnomalySeverity.LOW, 0L),
                Map.of(AnomalyType.LATENCY_SPIKE, 2L, AnomalyType.HIGH_ERROR_RATE, 2L),
                Map.of("payment-service", 3L, "order-service", 1L),
                Instant.now()
        );
        when(anomalyQueryService.getSummary()).thenReturn(summary);

        mockMvc.perform(get("/v1/anomalies/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAnomalies").value(4))
                .andExpect(jsonPath("$.countsBySeverity.CRITICAL").value(1))
                .andExpect(jsonPath("$.countsByType.LATENCY_SPIKE").value(2));
    }

    @Test
    @DisplayName("GET /v1/anomalies rejects invalid sort field with 400")
    void getAnomaliesInvalidSortReturns400() throws Exception {
        mockMvc.perform(get("/v1/anomalies?sortBy=badField"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private AnomalyResponse sampleAlert(UUID id, String service, AnomalyType type, AnomalySeverity severity) {
        return new AnomalyResponse(
                id, service, null, type, severity,
                450.0, 95.0, 8.2, 43.2, "ms",
                Instant.now(), Instant.now(), 1,
                "Observed abnormal metric deviation", List.of("t-1", "t-2")
        );
    }
}
