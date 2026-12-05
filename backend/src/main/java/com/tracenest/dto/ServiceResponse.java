package com.tracenest.dto;

import com.tracenest.entity.ServiceEntity;
import com.tracenest.health.model.ServiceHealthStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * ServiceResponse – Standard response object for registered microservice details.
 */
public record ServiceResponse(
        UUID id,
        String serviceName,
        String serviceDescription,
        String serviceStatus,
        Instant createdAt,
        String serviceUrl,
        String healthCheckUrl,
        ServiceHealthStatus healthStatus,
        Instant lastHealthCheckAt,
        Long healthResponseTimeMs,
        Instant lastSuccessfulCheckAt,
        String lastHealthError,
        boolean demo
) {
    /**
     * Backward-compatible constructor for unit tests constructed without health telemetry fields.
     */
    public ServiceResponse(
            UUID id,
            String serviceName,
            String serviceDescription,
            String serviceStatus,
            Instant createdAt
    ) {
        this(
                id,
                serviceName,
                serviceDescription,
                serviceStatus,
                createdAt,
                null,
                null,
                ServiceHealthStatus.UNKNOWN,
                null,
                null,
                null,
                null,
                false
        );
    }

    /**
     * Backward-compatible constructor for callers omitting demo flag.
     */
    public ServiceResponse(
            UUID id,
            String serviceName,
            String serviceDescription,
            String serviceStatus,
            Instant createdAt,
            String serviceUrl,
            String healthCheckUrl,
            ServiceHealthStatus healthStatus,
            Instant lastHealthCheckAt,
            Long healthResponseTimeMs,
            Instant lastSuccessfulCheckAt,
            String lastHealthError
    ) {
        this(
                id,
                serviceName,
                serviceDescription,
                serviceStatus,
                createdAt,
                serviceUrl,
                healthCheckUrl,
                healthStatus,
                lastHealthCheckAt,
                healthResponseTimeMs,
                lastSuccessfulCheckAt,
                lastHealthError,
                false
        );
    }

    /**
     * Map from database entity to external API response DTO.
     */
    public static ServiceResponse fromEntity(ServiceEntity entity) {
        if (entity == null) {
            return null;
        }
        return new ServiceResponse(
                entity.getId(),
                entity.getServiceName(),
                entity.getServiceDescription(),
                entity.getServiceStatus(),
                entity.getCreatedAt(),
                entity.getServiceUrl(),
                entity.getHealthCheckUrl(),
                entity.getHealthStatus() != null ? entity.getHealthStatus() : ServiceHealthStatus.UNKNOWN,
                entity.getLastHealthCheckAt(),
                entity.getHealthResponseTimeMs(),
                entity.getLastSuccessfulCheckAt(),
                entity.getLastHealthError(),
                entity.isDemo()
        );
    }
}
