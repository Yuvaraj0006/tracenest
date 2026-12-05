package com.tracenest.entity;

import com.tracenest.health.model.ServiceHealthStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * HealthCheckRecordEntity – Stores every historical health probe outcome for a registered service.
 */
@Entity
@Table(
        name = "health_check_records",
        indexes = {
                @Index(name = "idx_health_check_service_checked_at", columnList = "service_id, checked_at"),
                @Index(name = "idx_health_check_status", columnList = "status")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "service")
public class HealthCheckRecordEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private ServiceEntity service;

    @Column(name = "service_id", insertable = false, updatable = false)
    private UUID serviceId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ServiceHealthStatus status;

    @Column(name = "http_status_code")
    private Integer httpStatusCode;

    @Column(name = "response_time_ms")
    private Long responseTimeMs;

    @Size(max = 500)
    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @NotNull
    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt;
}
