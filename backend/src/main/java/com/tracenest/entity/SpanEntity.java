package com.tracenest.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * SpanEntity – Represents an individual unit of work / segment within a distributed trace.
 */
@Entity
@Table(
    name = "spans",
    indexes = {
        @Index(name = "idx_spans_span_id", columnList = "span_id"),
        @Index(name = "idx_spans_trace_id", columnList = "trace_id"),
        @Index(name = "idx_spans_parent_span_id", columnList = "parent_span_id"),
        @Index(name = "idx_spans_service_name", columnList = "service_name"),
        @Index(name = "idx_spans_start_time", columnList = "start_time"),
        @Index(name = "idx_spans_duration_ms", columnList = "duration_ms"),
        @Index(name = "idx_spans_status", columnList = "status")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = "trace")
public class SpanEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @NotBlank(message = "Span ID must not be blank")
    @Size(max = 64, message = "Span ID must not exceed 64 characters")
    @Column(name = "span_id", nullable = false, length = 64)
    private String spanId;

    @Size(max = 64, message = "Parent Span ID must not exceed 64 characters")
    @Column(name = "parent_span_id", length = 64)
    private String parentSpanId;

    @NotBlank(message = "Trace ID must not be blank")
    @Size(max = 64, message = "Trace ID must not exceed 64 characters")
    @Column(name = "trace_id", nullable = false, length = 64)
    private String traceId;

    @NotBlank(message = "Service name must not be blank")
    @Size(max = 100, message = "Service name must not exceed 100 characters")
    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @NotBlank(message = "Operation name must not be blank")
    @Size(max = 255, message = "Operation name must not exceed 255 characters")
    @Column(name = "operation_name", nullable = false, length = 255)
    private String operationName;

    @NotNull(message = "Start time must not be null")
    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @NotNull(message = "End time must not be null")
    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @NotNull(message = "Duration must not be null")
    @PositiveOrZero(message = "Duration must be greater than or equal to 0")
    @Column(name = "duration_ms", nullable = false)
    private Long durationMs;

    @Size(max = 20, message = "Span status must not exceed 20 characters")
    @Column(name = "status", length = 20)
    private String status;

    @Size(max = 100, message = "Environment must not exceed 100 characters")
    @Column(name = "environment", length = 100)
    private String environment;

    @Size(max = 1000, message = "Error message must not exceed 1000 characters")
    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(name = "attributes_json", columnDefinition = "TEXT")
    private String attributesJson;

    @Builder.Default
    @Column(name = "is_demo", nullable = false)
    private boolean demo = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trace_entity_id")
    private TraceEntity trace;
}
