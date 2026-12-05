package com.tracenest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * ServiceUpdateRequest – Payload for updating an existing microservice.
 */
public record ServiceUpdateRequest(
        @NotBlank(message = "Service name must not be blank")
        @Size(min = 2, max = 100, message = "Service name must not exceed 100 characters")
        String serviceName,

        @Size(max = 500, message = "Service description must not exceed 500 characters")
        String serviceDescription,

        @NotBlank(message = "Service status must not be blank")
        @Pattern(regexp = "^(ACTIVE|INACTIVE|DEGRADED|MAINTENANCE)$", message = "Service status must be ACTIVE, INACTIVE, DEGRADED, or MAINTENANCE")
        String serviceStatus,

        @Size(max = 500, message = "Service URL must not exceed 500 characters")
        String serviceUrl,

        @Size(max = 500, message = "Health-check URL must not exceed 500 characters")
        String healthCheckUrl,

        Boolean demo,

        @Size(max = 50, message = "Environment must not exceed 50 characters")
        String environment
) {
    /**
     * Backward-compatible constructor for callers not specifying URL fields.
     */
    public ServiceUpdateRequest(String serviceName, String serviceDescription, String serviceStatus) {
        this(serviceName, serviceDescription, serviceStatus, null, null, null, null);
    }

    /**
     * Backward-compatible constructor for callers not specifying demo flag.
     */
    public ServiceUpdateRequest(
            String serviceName,
            String serviceDescription,
            String serviceStatus,
            String serviceUrl,
            String healthCheckUrl
    ) {
        this(serviceName, serviceDescription, serviceStatus, serviceUrl, healthCheckUrl, null, null);
    }

    /**
     * Backward-compatible constructor for callers not specifying environment.
     */
    public ServiceUpdateRequest(
            String serviceName,
            String serviceDescription,
            String serviceStatus,
            String serviceUrl,
            String healthCheckUrl,
            Boolean demo
    ) {
        this(serviceName, serviceDescription, serviceStatus, serviceUrl, healthCheckUrl, demo, null);
    }
}
