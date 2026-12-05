package com.tracenest.tracing.model;

import java.time.Instant;
import java.util.Map;

/**
 * SpanModel – Internal telemetry representation of an observed span.
 */
public record SpanModel(
        String traceId,
        String spanId,
        String parentSpanId,
        String serviceName,
        String operationName,
        Instant startTime,
        Instant endTime,
        long durationMs,
        String httpMethod,
        String httpEndpoint,
        Integer httpStatusCode,
        Map<String, String> attributes,
        String status,
        String environment,
        String errorMessage,
        boolean demo
) {
    /**
     * Backward-compatible 15-argument constructor preserving existing callers.
     */
    public SpanModel(
            String traceId,
            String spanId,
            String parentSpanId,
            String serviceName,
            String operationName,
            Instant startTime,
            Instant endTime,
            long durationMs,
            String httpMethod,
            String httpEndpoint,
            Integer httpStatusCode,
            Map<String, String> attributes,
            String status,
            String environment,
            String errorMessage
    ) {
        this(
                traceId,
                spanId,
                parentSpanId,
                serviceName,
                operationName,
                startTime,
                endTime,
                durationMs,
                httpMethod,
                httpEndpoint,
                httpStatusCode,
                attributes,
                status,
                environment,
                errorMessage,
                attributes != null && "true".equalsIgnoreCase(attributes.get("demo"))
        );
    }

    /**
     * Backward-compatible 13-argument constructor preserving existing callers.
     */
    public SpanModel(
            String traceId,
            String spanId,
            String parentSpanId,
            String serviceName,
            String operationName,
            Instant startTime,
            Instant endTime,
            long durationMs,
            String httpMethod,
            String httpEndpoint,
            Integer httpStatusCode,
            Map<String, String> attributes,
            String status
    ) {
        this(
                traceId,
                spanId,
                parentSpanId,
                serviceName,
                operationName,
                startTime,
                endTime,
                durationMs,
                httpMethod,
                httpEndpoint,
                httpStatusCode,
                attributes,
                status,
                null,
                null,
                attributes != null && "true".equalsIgnoreCase(attributes.get("demo"))
        );
    }

    /**
     * Backward-compatible 12-argument constructor defaulting status from HTTP status code when omitted.
     */
    public SpanModel(
            String traceId,
            String spanId,
            String parentSpanId,
            String serviceName,
            String operationName,
            Instant startTime,
            Instant endTime,
            long durationMs,
            String httpMethod,
            String httpEndpoint,
            Integer httpStatusCode,
            Map<String, String> attributes
    ) {
        this(
                traceId,
                spanId,
                parentSpanId,
                serviceName,
                operationName,
                startTime,
                endTime,
                durationMs,
                httpMethod,
                httpEndpoint,
                httpStatusCode,
                attributes,
                (httpStatusCode != null && httpStatusCode >= 400) ? "ERROR" : "OK",
                null,
                null,
                attributes != null && "true".equalsIgnoreCase(attributes.get("demo"))
        );
    }
}
