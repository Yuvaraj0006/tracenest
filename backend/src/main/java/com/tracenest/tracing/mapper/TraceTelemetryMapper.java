package com.tracenest.tracing.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.tracing.model.SpanModel;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * TraceTelemetryMapper – Converts raw collected telemetry models into JPA entities.
 */
@Component
public class TraceTelemetryMapper {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final int MAX_ATTRIBUTE_VALUE_LENGTH = 512;
    private static final int MAX_ATTRIBUTES_JSON_LENGTH = 16384;

    /**
     * Map collected span telemetry to a persistent SpanEntity.
     */
    public SpanEntity toSpanEntity(SpanModel model, TraceEntity traceEntity) {
        return SpanEntity.builder()
                .spanId(truncate(model.spanId(), 64))
                .parentSpanId(truncate(model.parentSpanId(), 64))
                .traceId(truncate(model.traceId(), 64))
                .serviceName(truncate(nonBlankOrDefault(model.serviceName(), "unknown-service"), 100))
                .operationName(truncate(nonBlankOrDefault(model.operationName(), "unknown-operation"), 255))
                .startTime(model.startTime() != null ? model.startTime() : Instant.now())
                .endTime(model.endTime() != null ? model.endTime() : Instant.now())
                .durationMs(Math.max(0L, model.durationMs()))
                .status(truncate(model.status(), 20))
                .environment(truncate(model.environment(), 100))
                .errorMessage(truncate(model.errorMessage(), 1000))
                .attributesJson(serializeAttributes(model.attributes()))
                .demo(model.demo())
                .trace(traceEntity)
                .build();
    }

    /**
     * Create a new TraceEntity from span telemetry.
     */
    public TraceEntity toNewTraceEntity(SpanModel model) {
        String opName = nonBlankOrDefault(model.operationName(), "unknown-operation");
        String rawEndpoint = model.httpEndpoint() != null ? model.httpEndpoint() : "/" + opName;
        String endpoint = truncate(rawEndpoint, 255);
        String method = truncate(model.httpMethod() != null ? model.httpMethod() : "INTERNAL", 10);
        int status = model.httpStatusCode() != null
                ? model.httpStatusCode()
                : ("ERROR".equalsIgnoreCase(model.status()) ? 500 : 200);

        return TraceEntity.builder()
                .traceId(truncate(model.traceId(), 64))
                .serviceName(truncate(nonBlankOrDefault(model.serviceName(), "unknown-service"), 100))
                .endpoint(endpoint)
                .httpMethod(method)
                .statusCode(status)
                .durationMs(Math.max(0L, model.durationMs()))
                .timestamp(model.startTime() != null ? model.startTime() : Instant.now())
                .environment(truncate(model.environment(), 100))
                .demo(model.demo())
                .build();
    }

    public String serializeAttributes(Map<String, String> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return null;
        }
        Map<String, String> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                continue;
            }
            String value = isSensitiveAttribute(key)
                    ? "[REDACTED]"
                    : truncate(entry.getValue(), MAX_ATTRIBUTE_VALUE_LENGTH);
            sanitized.put(key, value);
        }
        if (sanitized.isEmpty()) {
            return null;
        }
        try {
            String json = OBJECT_MAPPER.writeValueAsString(sanitized);
            if (json.length() > MAX_ATTRIBUTES_JSON_LENGTH) {
                return json.substring(0, MAX_ATTRIBUTES_JSON_LENGTH);
            }
            return json;
        } catch (Exception ex) {
            return null;
        }
    }

    private static boolean isSensitiveAttribute(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("password")
                || lower.contains("secret")
                || lower.contains("token")
                || lower.contains("authorization")
                || lower.contains("api_key")
                || lower.contains("apikey")
                || lower.contains("cookie")
                || lower.contains("credential");
    }

    public static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }
}
