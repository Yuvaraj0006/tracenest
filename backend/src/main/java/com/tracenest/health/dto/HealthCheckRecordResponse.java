package com.tracenest.health.dto;

import com.tracenest.entity.HealthCheckRecordEntity;
import com.tracenest.health.model.ServiceHealthStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * API DTO representing a single historical health probe record for a service.
 */
public record HealthCheckRecordResponse(
        UUID id,
        UUID serviceId,
        ServiceHealthStatus status,
        Integer httpStatusCode,
        Long responseTimeMs,
        String errorMessage,
        Instant checkedAt
) {
    public static HealthCheckRecordResponse from(HealthCheckRecordEntity entity) {
        UUID resolvedServiceId = entity.getServiceId() != null
                ? entity.getServiceId()
                : (entity.getService() != null ? entity.getService().getId() : null);
        return new HealthCheckRecordResponse(
                entity.getId(),
                resolvedServiceId,
                entity.getStatus(),
                entity.getHttpStatusCode(),
                entity.getResponseTimeMs(),
                entity.getErrorMessage(),
                entity.getCheckedAt()
        );
    }
}
