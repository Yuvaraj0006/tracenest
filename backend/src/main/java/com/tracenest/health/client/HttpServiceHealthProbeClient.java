package com.tracenest.health.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.model.HealthProbeResult;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.security.HealthCheckUrlValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * HttpServiceHealthProbeClient – Executes SSRF-validated, timeout-bounded HTTP GET
 * health probes without forwarding internal credentials or following redirects.
 */
@Slf4j
@Component
public class HttpServiceHealthProbeClient implements ServiceHealthProbeClient {

    private static final int MAX_ERROR_LENGTH = 500;
    private static final Set<String> HEALTHY_JSON_STATES = Set.of("UP", "OK", "HEALTHY", "PASS");
    private static final Set<String> DEGRADED_JSON_STATES = Set.of(
            "DEGRADED", "WARN", "WARNING", "UNHEALTHY", "PARTIAL", "OUT_OF_SERVICE"
    );
    private static final Set<String> DOWN_JSON_STATES = Set.of("DOWN", "FAIL", "FAILED", "ERROR", "CRITICAL");

    private final HealthMonitoringProperties properties;
    private final HealthCheckUrlValidator urlValidator;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpServiceHealthProbeClient(
            HealthMonitoringProperties properties,
            HealthCheckUrlValidator urlValidator,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.urlValidator = urlValidator;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(200, properties.getHttp().getConnectTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public HealthProbeResult probe(String targetUrl) {
        Instant checkedAt = Instant.now();
        URI validatedUri;
        try {
            validatedUri = urlValidator.validate(targetUrl);
        } catch (IllegalArgumentException ex) {
            return new HealthProbeResult(
                    ServiceHealthStatus.UNKNOWN,
                    null,
                    checkedAt,
                    sanitizeMessage(ex.getMessage())
            );
        }

        String safeDisplayUrl = urlValidator.sanitizeForDisplay(validatedUri);
        int readTimeoutMs = Math.max(200, properties.getHttp().getReadTimeoutMs());
        long startNanos = System.nanoTime();

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(validatedUri)
                    .timeout(Duration.ofMillis(readTimeoutMs))
                    .header("Accept", "application/json")
                    .header("User-Agent", "TraceNest-HealthMonitor/1.0")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            return evaluateHttpResponse(response.statusCode(), response.body(), elapsedMs, Instant.now());
        } catch (HttpTimeoutException ex) {
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            log.warn("Health check timed out for {} after {} ms", safeDisplayUrl, elapsedMs);
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    Instant.now(),
                    sanitizeMessage("Health check timed out after " + readTimeoutMs + " ms")
            );
        } catch (ConnectException ex) {
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            log.warn("Health check connection failed for {}: {}", safeDisplayUrl, ex.getMessage());
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    Instant.now(),
                    "Service unreachable (connection refused)"
            );
        } catch (UnknownHostException ex) {
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            log.warn("Health check DNS resolution failed for {}", safeDisplayUrl);
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    Instant.now(),
                    "Service host could not be resolved"
            );
        } catch (IOException ex) {
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            log.warn("Health check I/O failure for {}: {}", safeDisplayUrl, ex.getMessage());
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    Instant.now(),
                    sanitizeMessage("Health probe connection error")
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            long elapsedMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    Instant.now(),
                    "Health check interrupted"
            );
        }
    }

    private HealthProbeResult evaluateHttpResponse(
            int statusCode,
            String body,
            long elapsedMs,
            Instant checkedAt
    ) {
        String reportedState = extractReportedHealthState(body);

        if (statusCode >= 300 && statusCode < 400) {
            return new HealthProbeResult(
                    ServiceHealthStatus.DOWN,
                    elapsedMs,
                    checkedAt,
                    "Redirects are not permitted during health checks (HTTP " + statusCode + ")",
                    statusCode
            );
        }

        if (statusCode >= 200 && statusCode < 300) {
            if (reportedState != null) {
                if (DEGRADED_JSON_STATES.contains(reportedState)) {
                    return new HealthProbeResult(
                            ServiceHealthStatus.DEGRADED,
                            elapsedMs,
                            checkedAt,
                            "Service reported degraded health state: " + reportedState,
                            statusCode
                    );
                }
                if (DOWN_JSON_STATES.contains(reportedState)) {
                    return new HealthProbeResult(
                            ServiceHealthStatus.DOWN,
                            elapsedMs,
                            checkedAt,
                            "Service reported unhealthy state: " + reportedState,
                            statusCode
                    );
                }
                if (!HEALTHY_JSON_STATES.contains(reportedState)) {
                    return new HealthProbeResult(
                            ServiceHealthStatus.DEGRADED,
                            elapsedMs,
                            checkedAt,
                            "Service reported non-standard health state: " + reportedState,
                            statusCode
                    );
                }
            }
            return new HealthProbeResult(ServiceHealthStatus.UP, elapsedMs, checkedAt, null, statusCode);
        }

        if (reportedState != null && DEGRADED_JSON_STATES.contains(reportedState)) {
            return new HealthProbeResult(
                    ServiceHealthStatus.DEGRADED,
                    elapsedMs,
                    checkedAt,
                    "Service responded HTTP " + statusCode + " with status " + reportedState,
                    statusCode
            );
        }

        String detail = reportedState != null
                ? "HTTP " + statusCode + " (" + reportedState + ")"
                : "Health endpoint returned HTTP " + statusCode;
        return new HealthProbeResult(
                ServiceHealthStatus.DOWN,
                elapsedMs,
                checkedAt,
                sanitizeMessage(detail),
                statusCode
        );
    }

    private String extractReportedHealthState(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        String trimmed = body.trim();
        if (!trimmed.startsWith("{")) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(trimmed);
            JsonNode statusNode = root.get("status");
            if (statusNode == null || !statusNode.isTextual()) {
                statusNode = root.get("state");
            }
            if (statusNode != null && statusNode.isTextual()) {
                String value = statusNode.asText().trim();
                return value.isEmpty() ? null : value.toUpperCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
            // Non-JSON or malformed payload handled safely via HTTP status
        }
        return null;
    }

    private String sanitizeMessage(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Health check failed";
        }
        String singleLine = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() > MAX_ERROR_LENGTH) {
            return singleLine.substring(0, MAX_ERROR_LENGTH - 3) + "...";
        }
        return singleLine;
    }
}
