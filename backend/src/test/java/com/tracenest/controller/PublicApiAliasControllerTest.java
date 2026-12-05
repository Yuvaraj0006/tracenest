package com.tracenest.controller;

import com.tracenest.alert.controller.AlertController;
import com.tracenest.alert.dto.AlertResponse;
import com.tracenest.alert.model.AlertConditionType;
import com.tracenest.alert.model.AlertSeverity;
import com.tracenest.alert.model.AlertStatus;
import com.tracenest.alert.service.AlertEvaluationService;
import com.tracenest.alert.service.AlertManagementService;
import com.tracenest.alert.service.AlertRuleService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({PublicApiAliasController.class, HealthController.class, AlertController.class})
class PublicApiAliasControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AlertManagementService alertManagementService;

    @MockBean
    private AlertRuleService alertRuleService;

    @MockBean
    private AlertEvaluationService alertEvaluationService;

    @Test
    @DisplayName("GET /health delegates to /v1/health and returns 200 UP")
    void healthAliasReturnsUp() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("GET /alerts delegates to /v1/alerts and returns 200 paginated alerts")
    void alertsAliasReturnsPagedAlerts() throws Exception {
        AlertResponse alert = new AlertResponse(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "High Error Rate",
                AlertConditionType.HIGH_ERROR_RATE,
                "payment-service",
                "High error rate on payment-service",
                "Error rate exceeded threshold",
                AlertSeverity.HIGH,
                AlertStatus.ACTIVE,
                12.5,
                5.0,
                "%",
                null,
                1,
                Instant.now(),
                Instant.now(),
                Instant.now(),
                null,
                null,
                null,
                null
        );

        when(alertManagementService.getAlerts(isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(alert)));

        mockMvc.perform(get("/alerts?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].serviceName").value("payment-service"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"));
    }
}
