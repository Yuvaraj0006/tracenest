package com.tracenest.health.dto;

import com.tracenest.entity.ServiceEntity;
import com.tracenest.health.model.HealthProbeResult;
import com.tracenest.health.model.ServiceHealthStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * ServiceHealthResponse – Detailed health status snapshot for a registered microservice.
 */
public record ServiceHealthResponse(
        UUID serviceId,
        String serviceName,
        String serviceStatus,
        String serviceUrl,
        String healthCheckUrl,
        String targetHealthUrl,
        ServiceHealthStatus healthStatus,
        Instant lastHealthCheckAt,
        Long responseTimeMs,
        Instant lastSuccessfulCheckAt,
        String lastErrorMessage,
        boolean demo
) {
    /**
     * Backward-compatible constructor omitting the demo flag.
     */
    public ServiceHealthResponse(
            UUID serviceId,
            String serviceName,
            String serviceStatus,
            String serviceUrl,
            String healthCheckUrl,
            String targetHealthUrl,
            ServiceHealthStatus healthStatus,
            Instant lastHealthCheckAt,
            Long responseTimeMs,
            Instant lastSuccessfulCheckAt,
            String lastErrorMessage
    ) {
        this(
                serviceId,
                serviceName,
                serviceStatus,
                serviceUrl,
                healthCheckUrl,
                targetHealthUrl,
                healthStatus,
                lastHealthCheckAt,
                responseTimeMs,
                lastSuccessfulCheckAt,
                lastErrorMessage,
                false
        );
    }
    /**
     * Builds an API response by overlaying any newer in-memory probe snapshot
     * onto the persisted {@link ServiceEntity} record.
     */
    public static ServiceHealthResponse from(ServiceEntity entity, HealthProbeResult snapshot) {
        if (entity == null) {
            return null;
        }
        ServiceHealthStatus effectiveStatus = entity.getHealthStatus() != null
                ? entity.getHealthStatus()
                : ServiceHealthStatus.UNKNOWN;
        Instant effectiveCheckedAt = entity.getLastHealthCheckAt();
        Long effectiveResponseMs = entity.getHealthResponseTimeMs();
        Instant effectiveLastSuccess = entity.getLastSuccessfulCheckAt();
        String effectiveError = entity.getLastHealthError();

        if (snapshot != null && snapshot.checkedAt() != null
                && (effectiveCheckedAt == null || !snapshot.checkedAt().isBefore(effectiveCheckedAt))) {
            effectiveStatus = snapshot.status();
            effectiveCheckedAt = snapshot.checkedAt();
            effectiveResponseMs = snapshot.responseTimeMs();
            if (snapshot.status() == ServiceHealthStatus.UP) {
                effectiveLastSuccess = snapshot.checkedAt();
                effectiveError = null;
            } else {
                effectiveError = snapshot.errorMessage();
            }
        }

        return new ServiceHealthResponse(
                entity.getId(),
                entity.getServiceName(),
                entity.getServiceStatus(),
                entity.getServiceUrl(),
                entity.getHealthCheckUrl(),
                entity.resolveTargetHealthUrl(),
                effectiveStatus,
                effectiveCheckedAt,
                effectiveResponseMs,
                effectiveLastSuccess,
                effectiveError,
                entity.isDemo()
        );
    }
}
