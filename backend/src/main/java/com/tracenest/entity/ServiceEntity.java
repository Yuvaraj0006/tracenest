package com.tracenest.entity;

import com.tracenest.health.model.ServiceHealthStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * ServiceEntity – Represents a registered microservice tracked by TraceNest,
 * including its health-check endpoint and persisted monitoring state.
 */
@Entity
@Table(
    name = "services",
    indexes = {
        @Index(name = "idx_services_name", columnList = "service_name", unique = true),
        @Index(name = "idx_services_status", columnList = "service_status"),
        @Index(name = "idx_services_health_status", columnList = "health_status")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class ServiceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank(message = "Service name must not be blank")
    @Size(max = 100, message = "Service name must not exceed 100 characters")
    @Column(name = "service_name", nullable = false, unique = true, length = 100)
    private String serviceName;

    @Size(max = 500, message = "Service description must not exceed 500 characters")
    @Column(name = "service_description", length = 500)
    private String serviceDescription;

    @NotBlank(message = "Service status must not be blank")
    @Size(max = 50, message = "Service status must not exceed 50 characters")
    @Column(name = "service_status", nullable = false, length = 50)
    private String serviceStatus;

    @Size(max = 500, message = "Service URL must not exceed 500 characters")
    @Column(name = "service_url", length = 500)
    private String serviceUrl;

    @Size(max = 500, message = "Health-check URL must not exceed 500 characters")
    @Column(name = "health_check_url", length = 500)
    private String healthCheckUrl;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "health_status", nullable = false, length = 20)
    private ServiceHealthStatus healthStatus = ServiceHealthStatus.UNKNOWN;

    @Column(name = "last_health_check_at")
    private Instant lastHealthCheckAt;

    @Column(name = "health_response_time_ms")
    private Long healthResponseTimeMs;

    @Column(name = "last_successful_check_at")
    private Instant lastSuccessfulCheckAt;

    @Size(max = 500, message = "Last health error must not exceed 500 characters")
    @Column(name = "last_health_error", length = 500)
    private String lastHealthError;

    @Builder.Default
    @Column(name = "is_demo", nullable = false)
    private boolean demo = false;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (healthStatus == null) {
            healthStatus = ServiceHealthStatus.UNKNOWN;
        }
    }

    /**
     * Resolves the effective health probe endpoint (explicit health-check URL first,
     * falling back to service base URL).
     */
    public String resolveTargetHealthUrl() {
        if (healthCheckUrl != null && !healthCheckUrl.isBlank()) {
            return healthCheckUrl.trim();
        }
        if (serviceUrl != null && !serviceUrl.isBlank()) {
            return serviceUrl.trim();
        }
        return null;
    }
}
