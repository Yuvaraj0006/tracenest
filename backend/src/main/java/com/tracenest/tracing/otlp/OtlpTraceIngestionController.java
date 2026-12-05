package com.tracenest.tracing.otlp;

import com.google.protobuf.util.JsonFormat;
import com.tracenest.tracing.config.OtlpIngestionProperties;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * OtlpTraceIngestionController – OTLP/HTTP trace receiver endpoint (`POST /api/v1/traces`).
 *
 * <p>Accepts standard OpenTelemetry OTLP/HTTP trace export requests encoded in either
 * {@code application/x-protobuf} or {@code application/json} (optionally gzip-compressed).</p>
 */
@RestController
@RequestMapping("/v1/traces")
@RequiredArgsConstructor
@Slf4j
public class OtlpTraceIngestionController {

    public static final String API_KEY_HEADER = "x-tracenest-api-key";
    private static final String MEDIA_TYPE_PROTOBUF = "application/x-protobuf";
    private static final MediaType PROTOBUF_MEDIA_TYPE = MediaType.parseMediaType(MEDIA_TYPE_PROTOBUF);

    private final OtlpTraceIngestionService ingestionService;
    private final OtlpIngestionProperties otlpProperties;

    @PostMapping(consumes = {MEDIA_TYPE_PROTOBUF, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<byte[]> receiveTraces(HttpServletRequest request) {
        verifyApiKeyIfConfigured(request.getHeader(API_KEY_HEADER));

        byte[] payload = readBoundedPayload(request);
        String contentType = request.getContentType();
        boolean isJson = contentType != null
                && contentType.toLowerCase(Locale.ROOT).contains(MediaType.APPLICATION_JSON_VALUE);

        if (isJson) {
            ingestionService.ingestJson(payload);
            String jsonResponse = printJsonResponse();
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(jsonResponse.getBytes(StandardCharsets.UTF_8));
        }

        ingestionService.ingestProtobuf(payload);
        byte[] protoResponse = ExportTraceServiceResponse.getDefaultInstance().toByteArray();
        return ResponseEntity.ok()
                .contentType(PROTOBUF_MEDIA_TYPE)
                .body(protoResponse);
    }

    private void verifyApiKeyIfConfigured(String suppliedKey) {
        String configuredKey = otlpProperties.getApiKey();
        if (configuredKey == null || configuredKey.isBlank()) {
            return;
        }
        if (suppliedKey == null) {
            log.warn("Rejected OTLP trace export: missing {} header", API_KEY_HEADER);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing or invalid API key");
        }
        byte[] expected = configuredKey.getBytes(StandardCharsets.UTF_8);
        byte[] actual = suppliedKey.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            log.warn("Rejected OTLP trace export: invalid {} header", API_KEY_HEADER);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing or invalid API key");
        }
    }

    private byte[] readBoundedPayload(HttpServletRequest request) {
        int maxBytes = Math.max(1024, otlpProperties.getMaxPayloadBytes());
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > maxBytes) {
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "OTLP trace payload exceeds maximum allowed size of " + maxBytes + " bytes"
            );
        }

        String contentEncoding = request.getHeader("Content-Encoding");
        boolean gzipped = contentEncoding != null
                && contentEncoding.toLowerCase(Locale.ROOT).contains("gzip");

        try (InputStream rawStream = request.getInputStream();
             InputStream effectiveStream = gzipped ? new GZIPInputStream(rawStream) : rawStream) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int total = 0;
            int read;
            while ((read = effectiveStream.read(chunk)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new ResponseStatusException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            "OTLP trace payload exceeds maximum allowed size of " + maxBytes + " bytes"
                    );
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read OTLP trace request body", ex);
        }
    }

    private static String printJsonResponse() {
        try {
            return JsonFormat.printer()
                    .omittingInsignificantWhitespace()
                    .print(ExportTraceServiceResponse.getDefaultInstance());
        } catch (Exception ex) {
            return "{}";
        }
    }
}
