package com.tracenest.tracing;

import com.google.protobuf.ByteString;
import com.google.protobuf.util.JsonFormat;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import com.tracenest.tracing.config.OtlpIngestionProperties;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceResponse;
import io.opentelemetry.proto.common.v1.AnyValue;
import io.opentelemetry.proto.common.v1.KeyValue;
import io.opentelemetry.proto.resource.v1.Resource;
import io.opentelemetry.proto.trace.v1.ResourceSpans;
import io.opentelemetry.proto.trace.v1.ScopeSpans;
import io.opentelemetry.proto.trace.v1.Span;
import io.opentelemetry.proto.trace.v1.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests verifying OTLP/HTTP trace ingestion (protobuf & JSON),
 * validation, size limits, duplicate suppression, and optional API key checks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OtlpTraceIngestionTest {

    private static final HexFormat HEX = HexFormat.of();
    private static final String PROTOBUF_CONTENT_TYPE = "application/x-protobuf";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Autowired
    private OtlpIngestionProperties otlpProperties;

    private String originalApiKey;
    private int originalMaxPayloadBytes;

    @BeforeEach
    void setUp() {
        originalApiKey = otlpProperties.getApiKey();
        originalMaxPayloadBytes = otlpProperties.getMaxPayloadBytes();
        spanRepository.deleteAll();
        traceRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        otlpProperties.setApiKey(originalApiKey);
        otlpProperties.setMaxPayloadBytes(originalMaxPayloadBytes);
    }

    @Test
    @DisplayName("POST /v1/traces ingests OTLP protobuf multi-service trace preserving parent-child hierarchy")
    void ingestProtobufMultiServiceTrace() throws Exception {
        String traceIdHex = "0af7651916cd43dd8448eb211c80319c";
        String orderSpanHex = "b7ad6b7169203331";
        String paymentSpanHex = "00f067aa0ba902b7";
        String inventorySpanHex = "1122334455667788";

        long t0 = TimeUnit.MILLISECONDS.toNanos(Instant.parse("2026-12-05T10:00:00Z").toEpochMilli());
        long t1 = t0 + TimeUnit.MILLISECONDS.toNanos(250);
        long tChildStart = t0 + TimeUnit.MILLISECONDS.toNanos(20);
        long tChildEnd = t0 + TimeUnit.MILLISECONDS.toNanos(190);
        long tGrandStart = t0 + TimeUnit.MILLISECONDS.toNanos(40);
        long tGrandEnd = t0 + TimeUnit.MILLISECONDS.toNanos(120);

        Span orderRoot = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(orderSpanHex)))
                .setName("POST /orders")
                .setStartTimeUnixNano(t0)
                .setEndTimeUnixNano(t1)
                .addAttributes(strAttr("http.request.method", "POST"))
                .addAttributes(strAttr("url.path", "/orders"))
                .addAttributes(intAttr("http.response.status_code", 201))
                .addAttributes(strAttr("authorization", "Bearer super-secret-jwt"))
                .setStatus(Status.newBuilder().setCode(Status.StatusCode.STATUS_CODE_OK).build())
                .build();

        Span paymentChild = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(paymentSpanHex)))
                .setParentSpanId(ByteString.copyFrom(HEX.parseHex(orderSpanHex)))
                .setName("charge-card")
                .setStartTimeUnixNano(tChildStart)
                .setEndTimeUnixNano(tChildEnd)
                .addAttributes(strAttr("payment.provider", "stripe"))
                .setStatus(Status.newBuilder().setCode(Status.StatusCode.STATUS_CODE_OK).build())
                .build();

        Span inventoryGrandChild = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(inventorySpanHex)))
                .setParentSpanId(ByteString.copyFrom(HEX.parseHex(paymentSpanHex)))
                .setName("reserve-stock")
                .setStartTimeUnixNano(tGrandStart)
                .setEndTimeUnixNano(tGrandEnd)
                .addAttributes(strAttr("db.system", "postgresql"))
                .setStatus(Status.newBuilder().setCode(Status.StatusCode.STATUS_CODE_OK).build())
                .build();

        ExportTraceServiceRequest request = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("order-service", "production", orderRoot))
                .addResourceSpans(resourceSpans("payment-service", "production", paymentChild))
                .addResourceSpans(resourceSpans("inventory-service", "staging", inventoryGrandChild))
                .build();

        MvcResult result = mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(request.toByteArray()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(PROTOBUF_CONTENT_TYPE))
                .andReturn();

        ExportTraceServiceResponse ack = ExportTraceServiceResponse.parseFrom(result.getResponse().getContentAsByteArray());
        assertThat(ack).isNotNull();

        TraceEntity trace = traceRepository.findByTraceId(traceIdHex).orElseThrow();
        assertThat(trace.getServiceName()).isEqualTo("order-service");
        assertThat(trace.getEnvironment()).isEqualTo("production");
        assertThat(trace.getEndpoint()).isEqualTo("/orders");
        assertThat(trace.getHttpMethod()).isEqualTo("POST");
        assertThat(trace.getStatusCode()).isEqualTo(201);
        assertThat(trace.getDurationMs()).isEqualTo(250L);

        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdHex);
        assertThat(spans).hasSize(3);

        SpanEntity root = spans.get(0);
        assertThat(root.getSpanId()).isEqualTo(orderSpanHex);
        assertThat(root.getParentSpanId()).isNull();
        assertThat(root.getServiceName()).isEqualTo("order-service");
        assertThat(root.getEnvironment()).isEqualTo("production");
        assertThat(root.getDurationMs()).isEqualTo(250L);
        assertThat(root.getAttributesJson()).doesNotContain("super-secret-jwt");
        assertThat(root.getAttributesJson()).contains("[REDACTED]");

        SpanEntity child = spans.get(1);
        assertThat(child.getSpanId()).isEqualTo(paymentSpanHex);
        assertThat(child.getParentSpanId()).isEqualTo(orderSpanHex);
        assertThat(child.getServiceName()).isEqualTo("payment-service");
        assertThat(child.getDurationMs()).isEqualTo(170L);

        SpanEntity grand = spans.get(2);
        assertThat(grand.getSpanId()).isEqualTo(inventorySpanHex);
        assertThat(grand.getParentSpanId()).isEqualTo(paymentSpanHex);
        assertThat(grand.getServiceName()).isEqualTo("inventory-service");
        assertThat(grand.getEnvironment()).isEqualTo("staging");
        assertThat(grand.getDurationMs()).isEqualTo(80L);

        mockMvc.perform(get("/v1/traces/" + traceIdHex))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value(traceIdHex))
                .andExpect(jsonPath("$.environment").value("production"))
                .andExpect(jsonPath("$.spans.length()").value(3));
    }

    @Test
    @DisplayName("POST /v1/traces ingests OTLP JSON payload with ERROR status and errorMessage")
    void ingestJsonErrorSpan() throws Exception {
        String traceIdHex = "4bf92f3577b34da6a3ce929d0e0e4736";
        String spanIdHex = "00f067aa0ba902b7";

        long t0 = TimeUnit.MILLISECONDS.toNanos(Instant.parse("2026-12-05T11:00:00Z").toEpochMilli());
        long t1 = t0 + TimeUnit.MILLISECONDS.toNanos(420);

        Span errorSpan = Span.newBuilder()
                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                .setSpanId(ByteString.copyFrom(HEX.parseHex(spanIdHex)))
                .setName("GET /payments/status")
                .setStartTimeUnixNano(t0)
                .setEndTimeUnixNano(t1)
                .addAttributes(strAttr("http.method", "GET"))
                .addAttributes(strAttr("http.target", "/payments/status"))
                .addAttributes(intAttr("http.status_code", 502))
                .setStatus(Status.newBuilder()
                        .setCode(Status.StatusCode.STATUS_CODE_ERROR)
                        .setMessage("Upstream gateway timed out")
                        .build())
                .build();

        ExportTraceServiceRequest request = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("payment-service", "qa", errorSpan))
                .build();

        String jsonPayload = JsonFormat.printer().print(request);

        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonPayload))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));

        SpanEntity savedSpan = spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdHex).get(0);
        assertThat(savedSpan.getServiceName()).isEqualTo("payment-service");
        assertThat(savedSpan.getEnvironment()).isEqualTo("qa");
        assertThat(savedSpan.getStatus()).isEqualTo("ERROR");
        assertThat(savedSpan.getErrorMessage()).isEqualTo("Upstream gateway timed out");
        assertThat(savedSpan.getDurationMs()).isEqualTo(420L);
        assertThat(savedSpan.getAttributesJson()).contains("\"http.target\":\"/payments/status\"");
    }

    @Test
    @DisplayName("POST /v1/traces ignores duplicate (traceId, spanId) spans without failing")
    void duplicateSpanIsIgnoredSafely() throws Exception {
        String traceIdA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String traceIdB = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String sharedSpanHex = "1111111111111111";

        long t0 = TimeUnit.MILLISECONDS.toNanos(Instant.parse("2026-12-05T12:00:00Z").toEpochMilli());
        long t1 = t0 + TimeUnit.MILLISECONDS.toNanos(50);

        ExportTraceServiceRequest firstReq = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("inventory-service", "prod",
                        Span.newBuilder()
                                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdA)))
                                .setSpanId(ByteString.copyFrom(HEX.parseHex(sharedSpanHex)))
                                .setName("check-inventory")
                                .setStartTimeUnixNano(t0)
                                .setEndTimeUnixNano(t1)
                                .build()))
                .build();

        // Resend identical (traceIdA, sharedSpanHex)
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(firstReq.toByteArray()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(firstReq.toByteArray()))
                .andExpect(status().isOk());

        assertThat(spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdA)).hasSize(1);

        // Same spanId under a different traceId MUST still be persisted
        ExportTraceServiceRequest secondTraceReq = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("inventory-service", "prod",
                        Span.newBuilder()
                                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdB)))
                                .setSpanId(ByteString.copyFrom(HEX.parseHex(sharedSpanHex)))
                                .setName("check-inventory")
                                .setStartTimeUnixNano(t0)
                                .setEndTimeUnixNano(t1)
                                .build()))
                .build();

        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(secondTraceReq.toByteArray()))
                .andExpect(status().isOk());

        assertThat(spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdB)).hasSize(1);
    }

    @Test
    @DisplayName("POST /v1/traces rejects empty, malformed, and oversized payloads cleanly")
    void invalidAndOversizedPayloadsRejected() throws Exception {
        // Empty protobuf body
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(new byte[0]))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Malformed protobuf bytes
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(new byte[]{0x08, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x0f, 0x7f}))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Malformed JSON
        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-valid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Empty JSON object with zero spans
        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Span with all-zero traceId
        ExportTraceServiceRequest zeroIdRequest = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("order-service", "prod",
                        Span.newBuilder()
                                .setTraceId(ByteString.copyFrom(new byte[16]))
                                .setSpanId(ByteString.copyFrom(HEX.parseHex("1111111111111111")))
                                .setName("bad-span")
                                .build()))
                .build();

        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(zeroIdRequest.toByteArray()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Oversized payload > maxPayloadBytes
        otlpProperties.setMaxPayloadBytes(1024);
        byte[] oversized = ("{\"resourceSpans\":[{\"note\":\"" + "a".repeat(2048) + "\"}]}")
                .getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    @DisplayName("POST /v1/traces enforces x-tracenest-api-key when OTLP API key is configured")
    void apiKeyAuthenticationEnforcedWhenConfigured() throws Exception {
        String configuredSecret = "tn-test-key-98765";
        otlpProperties.setApiKey(configuredSecret);

        String traceIdHex = "cccccccccccccccccccccccccccccccc";
        String spanIdHex = "2222222222222222";
        long t0 = TimeUnit.MILLISECONDS.toNanos(Instant.now().toEpochMilli());

        byte[] validPayload = ExportTraceServiceRequest.newBuilder()
                .addResourceSpans(resourceSpans("order-service", "production",
                        Span.newBuilder()
                                .setTraceId(ByteString.copyFrom(HEX.parseHex(traceIdHex)))
                                .setSpanId(ByteString.copyFrom(HEX.parseHex(spanIdHex)))
                                .setName("GET /health")
                                .setStartTimeUnixNano(t0)
                                .setEndTimeUnixNano(t0 + 1_000_000L)
                                .build()))
                .build()
                .toByteArray();

        // Missing API key -> 401
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Wrong API key -> 401
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .header("x-tracenest-api-key", "wrong-secret")
                        .content(validPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Correct API key -> 200
        mockMvc.perform(post("/v1/traces")
                        .contentType(PROTOBUF_CONTENT_TYPE)
                        .header("x-tracenest-api-key", configuredSecret)
                        .content(validPayload))
                .andExpect(status().isOk());

        assertThat(spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdHex)).hasSize(1);
    }

    @Test
    @DisplayName("POST /v1/traces preserves OTLP/JSON specification hex traceId and spanId strings")
    void ingestOtlpJsonSpecHexIds() throws Exception {
        String traceIdHex = "21839540514b4433bc3ab87f6d732fa4";
        String rootSpanHex = "1111222233334444";
        String childSpanHex = "aaaa222233334444";
        long t0 = TimeUnit.MILLISECONDS.toNanos(Instant.parse("2026-12-05T11:00:00Z").toEpochMilli());

        String otlpJsonHex = """
                {
                  "resourceSpans": [
                    {
                      "resource": {
                        "attributes": [
                          { "key": "service.name", "value": { "stringValue": "order-service" } },
                          { "key": "deployment.environment", "value": { "stringValue": "production" } }
                        ]
                      },
                      "scopeSpans": [
                        {
                          "spans": [
                            {
                              "traceId": "%s",
                              "spanId": "%s",
                              "name": "POST /api/v1/orders",
                              "startTimeUnixNano": "%d",
                              "endTimeUnixNano": "%d",
                              "status": { "code": 1 }
                            },
                            {
                              "traceId": "%s",
                              "spanId": "%s",
                              "parentSpanId": "%s",
                              "name": "POST /payments/authorize",
                              "startTimeUnixNano": "%d",
                              "endTimeUnixNano": "%d",
                              "status": { "code": 1 }
                            }
                          ]
                        }
                      ]
                    }
                  ]
                }
                """.formatted(
                traceIdHex, rootSpanHex, t0, t0 + 100_000_000L,
                traceIdHex, childSpanHex, rootSpanHex, t0 + 10_000_000L, t0 + 90_000_000L
        );

        mockMvc.perform(post("/v1/traces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(otlpJsonHex))
                .andExpect(status().isOk());

        TraceEntity savedTrace = traceRepository.findByTraceId(traceIdHex).orElseThrow();
        assertThat(savedTrace.getTraceId()).isEqualTo(traceIdHex);

        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(traceIdHex);
        assertThat(spans).hasSize(2);
        assertThat(spans.get(0).getSpanId()).isEqualTo(rootSpanHex);
        assertThat(spans.get(1).getSpanId()).isEqualTo(childSpanHex);
        assertThat(spans.get(1).getParentSpanId()).isEqualTo(rootSpanHex);
    }

    private static ResourceSpans resourceSpans(String serviceName, String environment, Span span) {
        return ResourceSpans.newBuilder()
                .setResource(Resource.newBuilder()
                        .addAttributes(strAttr("service.name", serviceName))
                        .addAttributes(strAttr("deployment.environment", environment))
                        .build())
                .addScopeSpans(ScopeSpans.newBuilder().addSpans(span).build())
                .build();
    }

    private static KeyValue strAttr(String key, String value) {
        return KeyValue.newBuilder()
                .setKey(key)
                .setValue(AnyValue.newBuilder().setStringValue(value).build())
                .build();
    }

    private static KeyValue intAttr(String key, long value) {
        return KeyValue.newBuilder()
                .setKey(key)
                .setValue(AnyValue.newBuilder().setIntValue(value).build())
                .build();
    }
}
