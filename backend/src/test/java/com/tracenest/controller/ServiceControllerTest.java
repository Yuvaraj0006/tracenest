package com.tracenest.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.dto.ServiceResponse;
import com.tracenest.dto.ServiceUpdateRequest;
import com.tracenest.exception.DuplicateResourceException;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.service.ServiceManagementService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ServiceController.class)
class ServiceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ServiceManagementService serviceManagementService;

    @Test
    @DisplayName("POST /v1/services registers service and returns 201")
    void registerServiceSuccess() throws Exception {
        UUID id = UUID.randomUUID();
        ServiceCreateRequest request = new ServiceCreateRequest("order-svc", "Order domain", "ACTIVE");
        ServiceResponse response = new ServiceResponse(id, "order-svc", "Order domain", "ACTIVE", Instant.now());

        when(serviceManagementService.registerService(any(ServiceCreateRequest.class))).thenReturn(response);

        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/services/" + id))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.serviceName").value("order-svc"));
    }

    @Test
    @DisplayName("POST /v1/services with duplicate name returns 409")
    void registerServiceDuplicate() throws Exception {
        ServiceCreateRequest request = new ServiceCreateRequest("order-svc", "Duplicate", "ACTIVE");

        when(serviceManagementService.registerService(any(ServiceCreateRequest.class)))
                .thenThrow(new DuplicateResourceException("Service with name 'order-svc' is already registered"));

        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("POST /v1/services with blank name returns 400")
    void registerServiceValidation() throws Exception {
        ServiceCreateRequest invalid = new ServiceCreateRequest("", "Desc", "ACTIVE");

        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.serviceName").exists());
    }

    @Test
    @DisplayName("GET /v1/services returns 200 and list")
    void getAllServices() throws Exception {
        ServiceResponse response = new ServiceResponse(UUID.randomUUID(), "auth-svc", "Auth domain", "ACTIVE", Instant.now());
        when(serviceManagementService.getAllServices()).thenReturn(List.of(response));

        mockMvc.perform(get("/v1/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].serviceName").value("auth-svc"));
    }

    @Test
    @DisplayName("GET /v1/services/{id} returns 200 when found")
    void getServiceByIdFound() throws Exception {
        UUID id = UUID.randomUUID();
        ServiceResponse response = new ServiceResponse(id, "auth-svc", "Auth domain", "ACTIVE", Instant.now());
        when(serviceManagementService.getServiceById(id)).thenReturn(response);

        mockMvc.perform(get("/v1/services/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test
    @DisplayName("GET /v1/services/{id} returns 404 when not found")
    void getServiceByIdNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        when(serviceManagementService.getServiceById(id))
                .thenThrow(new ResourceNotFoundException("Service with ID '" + id + "' not found"));

        mockMvc.perform(get("/v1/services/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("PUT /v1/services/{id} updates service and returns 200")
    void updateServiceSuccess() throws Exception {
        UUID id = UUID.randomUUID();
        ServiceUpdateRequest request = new ServiceUpdateRequest("order-svc-v2", "Updated", "DEGRADED");
        ServiceResponse response = new ServiceResponse(id, "order-svc-v2", "Updated", "DEGRADED", Instant.now());

        when(serviceManagementService.updateService(eq(id), any(ServiceUpdateRequest.class))).thenReturn(response);

        mockMvc.perform(put("/v1/services/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceName").value("order-svc-v2"))
                .andExpect(jsonPath("$.serviceStatus").value("DEGRADED"));
    }

    @Test
    @DisplayName("DELETE /v1/services/{id} returns 204")
    void deleteServiceSuccess() throws Exception {
        UUID id = UUID.randomUUID();
        doNothing().when(serviceManagementService).deleteService(id);

        mockMvc.perform(delete("/v1/services/{id}", id))
                .andExpect(status().isNoContent());
    }
}
