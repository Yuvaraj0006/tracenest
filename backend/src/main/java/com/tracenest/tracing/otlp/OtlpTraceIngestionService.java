package com.tracenest.tracing.otlp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.util.JsonFormat;
import com.tracenest.tracing.collector.TraceDataCollector;
import com.tracenest.tracing.model.SpanModel;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.trace.v1.ResourceSpans;
import io.opentelemetry.proto.trace.v1.ScopeSpans;
import io.opentelemetry.proto.trace.v1.Span;
import io.opentelemetry.proto.trace.v1.Status;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OtlpTraceIngestionService – Parses OpenTelemetry OTLP ExportTraceServiceRequest payloads
 * (protobuf or JSON) and routes converted spans into the existing {@link TraceDataCollector}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OtlpTraceIngestionService {

    private static final HexFormat HEX = HexFormat.of();
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final TraceDataCollector traceDataCollector;

    /**
     * Parse and ingest an OTLP trace export payload encoded as binary protobuf.
     *
     * @return number of spans processed from the request
     */
    public int ingestProtobuf(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("OTLP protobuf payload must not be empty");
        }
        try {
            ExportTraceServiceRequest request = ExportTraceServiceRequest.parseFrom(payload);
            return processExportRequest(request);
        } catch (InvalidProtocolBufferException ex) {
            throw new IllegalArgumentException("Malformed OTLP protobuf payload: " + ex.getMessage(), ex);
        }
    }

    /**
     * Parse and ingest an OTLP trace export payload encoded as OTLP/HTTP JSON.
     *
     * @return number of spans processed from the request
     */
    public int ingestJson(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("OTLP JSON payload must not be empty");
        }
        String json = new String(payload, StandardCharsets.UTF_8).trim();
        if (json.isEmpty()) {
            throw new IllegalArgumentException("OTLP JSON payload must not be empty");
        }
        try {
            String normalizedJson = normalizeOtlpHexIdsToBase64(json);
            ExportTraceServiceRequest.Builder builder = ExportTraceServiceRequest.newBuilder();
            JsonFormat.parser().ignoringUnknownFields().merge(normalizedJson, builder);
            return processExportRequest(builder.build());
        } catch (InvalidProtocolBufferException ex) {
            throw new IllegalArgumentException("Malformed OTLP JSON payload: " + ex.getMessage(), ex);
        }
    }

    /**
     * Converts OTLP/JSON hex traceId (32 hex chars) and spanId/parentSpanId (16 hex chars)
     * into Base64 so Protobuf {@link JsonFormat} preserves the exact byte IDs while remaining
     * compatible with callers that already supply Base64 bytes.
     */
    private static String normalizeOtlpHexIdsToBase64(String json) {
        try {
            JsonNode root = JSON_MAPPER.readTree(json);
            if (!(root instanceof ObjectNode rootObj)) {
                return json;
            }
            JsonNode resourceSpansNode = rootObj.get("resourceSpans");
            if (!(resourceSpansNode instanceof ArrayNode resourceSpans)) {
                return json;
            }
            for (JsonNode rs : resourceSpans) {
                JsonNode scopeSpansNode = rs.has("scopeSpans") ? rs.get("scopeSpans") : rs.get("instrumentationLibrarySpans");
                if (!(scopeSpansNode instanceof ArrayNode scopeSpans)) {
                    continue;
                }
                for (JsonNode ss : scopeSpans) {
                    JsonNode spansNode = ss.get("spans");
                    if (!(spansNode instanceof ArrayNode spans)) {
                        continue;
                    }
                    for (JsonNode sp : spans) {
                        if (sp instanceof ObjectNode spanObj) {
                            convertHexField(spanObj, "traceId", 32);
                            convertHexField(spanObj, "trace_id", 32);
                            convertHexField(spanObj, "spanId", 16);
                            convertHexField(spanObj, "span_id", 16);
                            convertHexField(spanObj, "parentSpanId", 16);
                            convertHexField(spanObj, "parent_span_id", 16);
                            if (spanObj.get("links") instanceof ArrayNode links) {
                                for (JsonNode link : links) {
                                    if (link instanceof ObjectNode linkObj) {
                                        convertHexField(linkObj, "traceId", 32);
                                        convertHexField(linkObj, "trace_id", 32);
                                        convertHexField(linkObj, "spanId", 16);
                                        convertHexField(linkObj, "span_id", 16);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return JSON_MAPPER.writeValueAsString(rootObj);
        } catch (Exception ex) {
            return json;
        }
    }

    private static void convertHexField(ObjectNode obj, String fieldName, int expectedHexLength) {
        JsonNode valNode = obj.get(fieldName);
        if (valNode == null || !valNode.isTextual()) {
            return;
        }
        String raw = valNode.asText().trim();
        if (raw.length() != expectedHexLength || !isHexString(raw)) {
            return;
        }
        byte[] bytes = HEX.parseHex(raw);
        obj.put(fieldName, Base64.getEncoder().encodeToString(bytes));
    }

    private static boolean isHexString(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hexDigit = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!hexDigit) {
                return false;
            }
        }
        return true;
    }

    private int processExportRequest(ExportTraceServiceRequest request) {
        List<SpanModel> models = new ArrayList<>();

        for (ResourceSpans resourceSpans : request.getResourceSpansList()) {
            Map<String, String> resourceAttributes = extractAttributes(
                    resourceSpans.hasResource() ? resourceSpans.getResource().getAttributesList() : List.of()
            );
            String serviceName = firstNonBlank(resourceAttributes.get("service.name"), "unknown-service");
            String environment = firstNonBlank(
                    resourceAttributes.get("deployment.environment"),
                    resourceAttributes.get("deployment.environment.name")
            );

            for (ScopeSpans scopeSpans : resourceSpans.getScopeSpansList()) {
                for (Span span : scopeSpans.getSpansList()) {
                    SpanModel model = convertSpan(span, serviceName, environment, resourceAttributes);
                    models.add(model);
                }
            }
        }

        if (models.isEmpty()) {
            throw new IllegalArgumentException("OTLP trace request must contain at least one span");
        }

        for (SpanModel model : models) {
            traceDataCollector.collectSpan(model);
        }

        log.debug("Ingested {} OTLP span(s) via collector", models.size());
        return models.size();
    }

    private SpanModel convertSpan(
            Span span,
            String serviceName,
            String environment,
            Map<String, String> resourceAttributes
    ) {
        String traceId = toNonZeroHexId(span.getTraceId());
        String spanId = toNonZeroHexId(span.getSpanId());
        if (traceId == null || spanId == null) {
            throw new IllegalArgumentException("OTLP span must include valid non-zero traceId and spanId");
        }

        String parentSpanId = toNonZeroHexId(span.getParentSpanId());
        String operationName = firstNonBlank(span.getName(), "unknown-operation");

        long startNanos = span.getStartTimeUnixNano();
        long endNanos = span.getEndTimeUnixNano();
        Instant startTime = startNanos > 0 ? instantFromNanos(startNanos) : Instant.now();
        Instant endTime = (endNanos >= startNanos && startNanos > 0) ? instantFromNanos(endNanos) : startTime;
        long durationMs = (startNanos > 0 && endNanos > startNanos)
                ? (endNanos - startNanos) / 1_000_000L
                : 0L;

        Map<String, String> attributes = new LinkedHashMap<>(resourceAttributes);
        attributes.putAll(extractAttributes(span.getAttributesList()));

        String httpMethod = firstNonBlank(
                attributes.get("http.request.method"),
                attributes.get("http.method")
        );
        String httpEndpoint = firstNonBlank(
                attributes.get("url.path"),
                attributes.get("http.route"),
                attributes.get("http.target"),
                attributes.get("url.full"),
                attributes.get("http.url")
        );
        Integer httpStatusCode = parseInteger(firstNonBlank(
                attributes.get("http.response.status_code"),
                attributes.get("http.status_code")
        ));

        Status protoStatus = span.hasStatus() ? span.getStatus() : Status.getDefaultInstance();
        String status = resolveStatus(protoStatus, httpStatusCode);
        String errorMessage = resolveErrorMessage(protoStatus, span, attributes, status);
        boolean isDemo = "true".equalsIgnoreCase(attributes.get("demo"));

        return new SpanModel(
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
                isDemo
        );
    }

    private static String resolveStatus(Status protoStatus, Integer httpStatusCode) {
        if (protoStatus.getCode() == Status.StatusCode.STATUS_CODE_ERROR) {
            return "ERROR";
        }
        if (protoStatus.getCode() == Status.StatusCode.STATUS_CODE_OK) {
            return "OK";
        }
        if (httpStatusCode != null && httpStatusCode >= 400) {
            return "ERROR";
        }
        return "OK";
    }

    private static String resolveErrorMessage(
            Status protoStatus,
            Span span,
            Map<String, String> attributes,
            String resolvedStatus
    ) {
        if (protoStatus.getMessage() != null && !protoStatus.getMessage().isBlank()) {
            return protoStatus.getMessage().trim();
        }
        for (Span.Event event : span.getEventsList()) {
            if ("exception".equalsIgnoreCase(event.getName())) {
                Map<String, String> eventAttrs = extractAttributes(event.getAttributesList());
                String exceptionMsg = firstNonBlank(
                        eventAttrs.get("exception.message"),
                        eventAttrs.get("exception.type")
                );
                if (exceptionMsg != null) {
                    return exceptionMsg;
                }
            }
        }
        if ("ERROR".equals(resolvedStatus)) {
            return firstNonBlank(
                    attributes.get("error.message"),
                    attributes.get("exception.message")
            );
        }
        return null;
    }

    private static Map<String, String> extractAttributes(List<KeyValue> keyValues) {
        Map<String, String> result = new LinkedHashMap<>();
        if (keyValues == null) {
            return result;
        }
        for (KeyValue kv : keyValues) {
            if (kv.getKey() != null && !kv.getKey().isBlank() && kv.hasValue()) {
                result.put(kv.getKey(), anyValueToString(kv.getValue()));
            }
        }
        return result;
    }

    private static String anyValueToString(AnyValue value) {
        return switch (value.getValueCase()) {
            case STRING_VALUE -> value.getStringValue();
            case INT_VALUE -> String.valueOf(value.getIntValue());
            case DOUBLE_VALUE -> String.valueOf(value.getDoubleValue());
            case BOOL_VALUE -> String.valueOf(value.getBoolValue());
            case BYTES_VALUE -> HEX.formatHex(value.getBytesValue().toByteArray());
            case ARRAY_VALUE -> value.getArrayValue().getValuesList().stream()
                    .map(OtlpTraceIngestionService::anyValueToString)
                    .toList()
                    .toString();
            case KVLIST_VALUE -> value.getKvlistValue().getValuesList().stream()
                    .map(entry -> entry.getKey() + "=" + anyValueToString(entry.getValue()))
                    .toList()
                    .toString();
            case VALUE_NOT_SET -> "";
        };
    }

    private static String toNonZeroHexId(ByteString bytes) {
        if (bytes == null || bytes.isEmpty()) {
            return null;
        }
        byte[] raw = bytes.toByteArray();
        boolean nonZero = false;
        for (byte b : raw) {
            if (b != 0) {
                nonZero = true;
                break;
            }
        }
        return nonZero ? HEX.formatHex(raw) : null;
    }

    private static Instant instantFromNanos(long epochNanos) {
        long seconds = Math.floorDiv(epochNanos, 1_000_000_000L);
        long nanos = Math.floorMod(epochNanos, 1_000_000_000L);
        return Instant.ofEpochSecond(seconds, nanos);
    }

    private static Integer parseInteger(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }
}
