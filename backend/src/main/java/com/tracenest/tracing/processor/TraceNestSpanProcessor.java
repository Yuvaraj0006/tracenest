package com.tracenest.tracing.processor;

import com.tracenest.tracing.collector.TraceDataCollector;
import com.tracenest.tracing.model.SpanModel;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * TraceNestSpanProcessor – OpenTelemetry SpanProcessor that intercepts all finished
 * spans from application and web instrumentation, transforming and handing them to the collector.
 */
@Slf4j
@Component
public class TraceNestSpanProcessor implements SpanProcessor {

    private final TraceDataCollector collector;
    private final String serviceName;

    public TraceNestSpanProcessor(
            TraceDataCollector collector,
            @Value("${spring.application.name:tracenest-backend}") String serviceName
    ) {
        this.collector = collector;
        this.serviceName = serviceName;
    }

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {
        // No-op on start; telemetry is collected when spans complete
    }

    @Override
    public boolean isStartRequired() {
        return false;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        if (span == null) {
            return;
        }

        try {
            SpanData data = span.toSpanData();
            String traceId = data.getTraceId();
            String spanId = data.getSpanId();
            String parentSpanId = span.getParentSpanContext().isValid() ? span.getParentSpanContext().getSpanId() : null;
            String operationName = data.getName();

            long startMs = TimeUnit.NANOSECONDS.toMillis(data.getStartEpochNanos());
            long endMs = TimeUnit.NANOSECONDS.toMillis(data.getEndEpochNanos());
            long durationMs = Math.max(0L, endMs - startMs);

            Instant startTime = Instant.ofEpochMilli(startMs);
            Instant endTime = Instant.ofEpochMilli(endMs);

            Attributes attributes = data.getAttributes();
            String httpMethod = extractAttribute(attributes, "http.request.method", "http.method");
            String endpoint = extractAttribute(attributes, "http.route", "url.path", "http.target");
            Integer httpStatusCode = extractIntegerAttribute(attributes, "http.response.status_code", "http.status_code");

            // Extract HTTP method and route from standard Spring MVC span names (e.g. "http get /v1/demo/trace")
            if (operationName != null && operationName.toLowerCase().startsWith("http ")) {
                String[] parts = operationName.split(" ", 3);
                if (parts.length >= 2 && httpMethod == null) {
                    httpMethod = parts[1].toUpperCase();
                }
                if (parts.length >= 3 && endpoint == null) {
                    endpoint = parts[2];
                }
            }

            if (httpStatusCode == null && data.getStatus().getStatusCode() == StatusCode.ERROR) {
                httpStatusCode = 500;
            }

            String spanStatus = (data.getStatus().getStatusCode() == StatusCode.ERROR
                    || (httpStatusCode != null && httpStatusCode >= 400)) ? "ERROR" : "OK";

            Map<String, String> attributeMap = new HashMap<>();
            attributes.forEach((key, val) -> {
                // Safeguard against collecting sensitive values
                String keyStr = key.getKey();
                if (!keyStr.toLowerCase().contains("password") && !keyStr.toLowerCase().contains("secret")) {
                    attributeMap.put(keyStr, String.valueOf(val));
                }
            });

            SpanModel model = new SpanModel(
                    traceId,
                    spanId,
                    parentSpanId,
                    serviceName,
                    operationName,
                    startTime,
                    endTime,
                    durationMs,
                    httpMethod,
                    endpoint,
                    httpStatusCode,
                    Collections.unmodifiableMap(attributeMap),
                    spanStatus
            );

            collector.collectSpan(model);
        } catch (Exception ex) {
            log.warn("Failed to collect telemetry for span: {}", ex.getMessage());
        }
    }

    @Override
    public boolean isEndRequired() {
        return true;
    }

    @Override
    public CompletableResultCode shutdown() {
        return CompletableResultCode.ofSuccess();
    }

    @Override
    public CompletableResultCode forceFlush() {
        return CompletableResultCode.ofSuccess();
    }

    private String extractAttribute(Attributes attributes, String... keys) {
        for (String key : keys) {
            String val = attributes.get(AttributeKey.stringKey(key));
            if (val != null && !val.isBlank()) {
                return val;
            }
        }
        return null;
    }

    private Integer extractIntegerAttribute(Attributes attributes, String... keys) {
        for (String key : keys) {
            Long val = attributes.get(AttributeKey.longKey(key));
            if (val != null) {
                return val.intValue();
            }
        }
        return null;
    }
}
