package com.tracenest.tracing.model;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tracenest.entity.SpanEntity;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

/**
 * SpanResponse – API response DTO for individual span information.
 */
public record SpanResponse(
        UUID id,
        String spanId,
        String parentSpanId,
        String traceId,
        String serviceName,
        String operationName,
        Instant startTime,
        Instant endTime,
        Long durationMs,
        String status,
        String environment,
        String errorMessage,
        Map<String, String> attributes,
        boolean demo
) {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, String>> MAP_TYPE = new TypeReference<>() {};

    /**
     * Backward-compatible constructor preserving existing 9-argument callers.
     */
    public SpanResponse(
            UUID id,
            String spanId,
            String parentSpanId,
            String traceId,
            String serviceName,
            String operationName,
            Instant startTime,
            Instant endTime,
            Long durationMs
    ) {
        this(id, spanId, parentSpanId, traceId, serviceName, operationName, startTime, endTime, durationMs,
                null, null, null, Collections.emptyMap(), false);
    }

    public static SpanResponse fromEntity(SpanEntity entity) {
        if (entity == null) {
            return null;
        }
        return new SpanResponse(
                entity.getId(),
                entity.getSpanId(),
                entity.getParentSpanId(),
                entity.getTraceId(),
                entity.getServiceName(),
                entity.getOperationName(),
                entity.getStartTime(),
                entity.getEndTime(),
                entity.getDurationMs(),
                entity.getStatus(),
                entity.getEnvironment(),
                entity.getErrorMessage(),
                parseAttributes(entity.getAttributesJson()),
                entity.isDemo()
        );
    }

    private static Map<String, String> parseAttributes(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, String> parsed = OBJECT_MAPPER.readValue(json, MAP_TYPE);
            return parsed != null ? parsed : Collections.emptyMap();
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }
}
