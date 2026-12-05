package com.tracenest.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * TraceEntity – Represents an end-to-end distributed execution trace.
 */
@Entity
@Table(
    name = "traces",
    indexes = {
        @Index(name = "idx_traces_trace_id", columnList = "trace_id"),
        @Index(name = "idx_traces_service_name", columnList = "service_name"),
        @Index(name = "idx_traces_timestamp", columnList = "timestamp"),
        @Index(name = "idx_traces_status_code", columnList = "status_code")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "spans")
public class TraceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank(message = "Trace ID must not be blank")
    @Size(max = 64, message = "Trace ID must not exceed 64 characters")
    @Column(name = "trace_id", nullable = false, length = 64)
    private String traceId;

    @NotBlank(message = "Service name must not be blank")
    @Size(max = 100, message = "Service name must not exceed 100 characters")
    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @NotBlank(message = "Endpoint must not be blank")
    @Size(max = 255, message = "Endpoint must not exceed 255 characters")
    @Column(name = "endpoint", nullable = false, length = 255)
    private String endpoint;

    @NotBlank(message = "HTTP method must not be blank")
    @Size(max = 10, message = "HTTP method must not exceed 10 characters")
    @Column(name = "http_method", nullable = false, length = 10)
    private String httpMethod;

    @NotNull(message = "Status code must not be null")
    @Column(name = "status_code", nullable = false)
    private Integer statusCode;

    @NotNull(message = "Duration must not be null")
    @PositiveOrZero(message = "Duration must be greater than or equal to 0")
    @Column(name = "duration_ms", nullable = false)
    private Long durationMs;

    @NotNull(message = "Timestamp must not be null")
    @Column(name = "timestamp", nullable = false)
    private Instant timestamp;

    @Size(max = 100, message = "Environment must not exceed 100 characters")
    @Column(name = "environment", length = 100)
    private String environment;

    @Builder.Default
    @Column(name = "is_demo", nullable = false)
    private boolean demo = false;

    @OneToMany(mappedBy = "trace", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<SpanEntity> spans = new ArrayList<>();

    /**
     * Helper method to maintain bidirectional relationship consistency.
     */
    public void addSpan(SpanEntity span) {
        if (span != null) {
            spans.add(span);
            span.setTrace(this);
        }
    }

    public void removeSpan(SpanEntity span) {
        if (span != null) {
            spans.remove(span);
            span.setTrace(null);
        }
    }
}
