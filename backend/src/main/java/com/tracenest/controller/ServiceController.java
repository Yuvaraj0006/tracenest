package com.tracenest.controller;

import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.dto.ServiceResponse;
import com.tracenest.dto.ServiceUpdateRequest;
import com.tracenest.service.ServiceManagementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * ServiceController – REST API for microservice registration and lifecycle management.
 *
 * <p>Base endpoint: {@code /api/v1/services} (via {@code /api} servlet context-path)</p>
 */
@RestController
@RequestMapping("/v1/services")
@RequiredArgsConstructor
public class ServiceController {

    private final ServiceManagementService serviceManagementService;

    /**
     * Register a new monitored microservice.
     *
     * @param request the registration request payload
     * @return 201 Created with the created service body and Location header
     */
    @PostMapping
    public ResponseEntity<ServiceResponse> registerService(@Valid @RequestBody ServiceCreateRequest request) {
        ServiceResponse created = serviceManagementService.registerService(request);
        URI location = URI.create("/api/v1/services/" + created.id());
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Get all registered microservices.
     *
     * @return 200 OK with the list of services
     */
    @GetMapping
    public ResponseEntity<List<ServiceResponse>> getAllServices() {
        return ResponseEntity.ok(serviceManagementService.getAllServices());
    }

    /**
     * Get details of a specific microservice by its ID.
     *
     * @param id the UUID of the service
     * @return 200 OK with the service details
     */
    @GetMapping("/{id}")
    public ResponseEntity<ServiceResponse> getServiceById(@PathVariable UUID id) {
        return ResponseEntity.ok(serviceManagementService.getServiceById(id));
    }

    /**
     * Update an existing microservice.
     *
     * @param id the UUID of the service to update
     * @param request the updated service information
     * @return 200 OK with the updated service details
     */
    @PutMapping("/{id}")
    public ResponseEntity<ServiceResponse> updateService(
            @PathVariable UUID id,
            @Valid @RequestBody ServiceUpdateRequest request
    ) {
        return ResponseEntity.ok(serviceManagementService.updateService(id, request));
    }

    /**
     * Delete a registered microservice.
     *
     * @param id the UUID of the service to delete
     * @return 204 No Content
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteService(@PathVariable UUID id) {
        serviceManagementService.deleteService(id);
        return ResponseEntity.noContent().build();
    }
}
