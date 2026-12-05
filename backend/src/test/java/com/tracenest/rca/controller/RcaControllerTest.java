package com.tracenest.rca.controller;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.rca.dto.RootCauseAnalysisResponse;
import com.tracenest.rca.model.IncidentStatus;
import com.tracenest.rca.service.RootCauseAnalysisService;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RcaController.class)
class RcaControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RootCauseAnalysisService rcaService;

    @Test
    @DisplayName("POST /v1/rca/analyze/{anomalyId} runs RCA and returns 200")
    void analyzeAnomalyReturns200() throws Exception {
        UUID anomalyId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        RootCauseAnalysisResponse response = sampleRca(incidentId, anomalyId);

        when(rcaService.analyzeAnomaly(anomalyId)).thenReturn(response);

        mockMvc.perform(post("/v1/rca/analyze/{anomalyId}", anomalyId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(incidentId.toString()))
                .andExpect(jsonPath("$.confidenceScore").value(0.84))
                .andExpect(jsonPath("$.affectedOperation").value("chargeCard"));
    }

    @Test
    @DisplayName("GET /v1/rca/anomalies/{anomalyId} returns 200 when analyzed and 404 when missing")
    void getRcaForAnomalyFoundAndNotFound() throws Exception {
        UUID anomalyId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        when(rcaService.getRcaForAnomaly(anomalyId)).thenReturn(sampleRca(incidentId, anomalyId));

        mockMvc.perform(get("/v1/rca/anomalies/{anomalyId}", anomalyId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(incidentId.toString()));

        UUID missing = UUID.randomUUID();
        when(rcaService.getRcaForAnomaly(missing))
                .thenThrow(new ResourceNotFoundException("Root cause analysis has not been run yet"));

        mockMvc.perform(get("/v1/rca/anomalies/{anomalyId}", missing))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("GET /v1/rca/incidents returns paginated incidents and GET /v1/rca/incidents/{id} returns details")
    void getIncidentsAndById() throws Exception {
        UUID anomalyId = UUID.randomUUID();
        UUID incidentId = UUID.randomUUID();
        RootCauseAnalysisResponse response = sampleRca(incidentId, anomalyId);

        when(rcaService.getIncidents(isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(response)));
        when(rcaService.getIncidentById(incidentId)).thenReturn(response);

        mockMvc.perform(get("/v1/rca/incidents?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].incidentId").value(incidentId.toString()));

        mockMvc.perform(get("/v1/rca/incidents/{incidentId}", incidentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspectedRootCause").exists());
    }

    @Test
    @DisplayName("GET /v1/rca/incidents rejects invalid sort field with 400")
    void getIncidentsRejectsInvalidSort() throws Exception {
        mockMvc.perform(get("/v1/rca/incidents?sortBy=invalidField"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private RootCauseAnalysisResponse sampleRca(UUID incidentId, UUID anomalyId) {
        return new RootCauseAnalysisResponse(
                incidentId, IncidentStatus.OPEN, true, List.of(anomalyId),
                List.of("api-gateway", "payment-service"),
                "Most likely contributing factor: operation 'chargeCard' in service 'payment-service'",
                "chargeCard", AnomalySeverity.CRITICAL, 0.84, "HIGH",
                "Latency spike detected", "Ranked #1 with score 84.0/100",
                List.of("trace-1"), List.of("Critical path share 84%"),
                List.of("Leaf error inside payment-service/chargeCard"),
                List.of("Check payment gateway latency and logs"),
                Instant.now()
        );
    }
}
