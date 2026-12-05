package com.tracenest.health;

import com.sun.net.httpserver.HttpServer;
import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.dto.ServiceResponse;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.repository.ServiceRepository;
import com.tracenest.service.ServiceManagementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "tracenest.health-monitoring.http.connect-timeout-ms=500",
        "tracenest.health-monitoring.http.read-timeout-ms=400",
        "tracenest.health-monitoring.http.max-concurrency=4"
})
class ServiceHealthMonitoringIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private ServiceManagementService serviceManagementService;

    @Autowired
    private ServiceHealthMonitoringService healthMonitoringService;

    private HttpServer mockServer;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        serviceRepository.deleteAll();
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockServer.setExecutor(Executors.newCachedThreadPool());

        mockServer.createContext("/health/up", exchange -> writeJson(exchange, 200, "{\"status\":\"UP\"}"));
        mockServer.createContext("/health/degraded", exchange -> writeJson(exchange, 200, "{\"status\":\"DEGRADED\"}"));
        mockServer.createContext("/health/unhealthy", exchange -> writeJson(exchange, 503, "{\"status\":\"DOWN\"}"));
        mockServer.createContext("/health/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://169.254.169.254/latest/meta-data/");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        mockServer.createContext("/health/slow", exchange -> {
            try {
                Thread.sleep(900);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writeJson(exchange, 200, "{\"status\":\"UP\"}");
        });

        mockServer.start();
        baseUrl = "http://127.0.0.1:" + mockServer.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @Test
    @DisplayName("Newly registered services start UNKNOWN until verified, and manual check sets UP")
    void manualHealthCheckAndInitialUnknown() throws Exception {
        ServiceResponse created = serviceManagementService.registerService(
                new ServiceCreateRequest(
                        "orders-service",
                        "Order management",
                        "ACTIVE",
                        baseUrl,
                        baseUrl + "/health/up"
                )
        );

        assertThat(created.healthStatus()).isEqualTo(ServiceHealthStatus.UNKNOWN);

        mockMvc.perform(get("/v1/health/services/{id}", created.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthStatus").value("UNKNOWN"));

        mockMvc.perform(post("/v1/health/services/{id}/check", created.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceName").value("orders-service"))
                .andExpect(jsonPath("$.healthStatus").value("UP"))
                .andExpect(jsonPath("$.responseTimeMs").isNumber())
                .andExpect(jsonPath("$.lastSuccessfulCheckAt").isNotEmpty());

        // Trigger a second manual check and verify persisted history endpoint (newest first)
        mockMvc.perform(post("/v1/health/services/{id}/check", created.id()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v1/health/services/{id}/history", created.id())
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].serviceId").value(created.id().toString()))
                .andExpect(jsonPath("$[0].status").value("UP"))
                .andExpect(jsonPath("$[0].httpStatusCode").value(200))
                .andExpect(jsonPath("$[0].responseTimeMs").isNumber());

        // Unknown service returns 404
        mockMvc.perform(get("/v1/health/services/{id}/history", java.util.UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Checks multiple services independently across UP, DEGRADED, DOWN, timeout, unreachable, and UNKNOWN with accurate summary")
    void checksMultipleServicesAndComputesAccurateSummary() throws Exception {
        int unusedPort = findClosedPort();

        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-up", "Healthy", "ACTIVE", null, baseUrl + "/health/up"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-degraded", "Degraded", "ACTIVE", null, baseUrl + "/health/degraded"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-unhealthy-503", "Unhealthy", "ACTIVE", null, baseUrl + "/health/unhealthy"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-timeout", "Slow", "ACTIVE", null, baseUrl + "/health/slow"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-unreachable", "Offline", "ACTIVE", null, "http://127.0.0.1:" + unusedPort + "/health"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-redirect", "Redirect", "ACTIVE", null, baseUrl + "/health/redirect"));
        serviceManagementService.registerService(new ServiceCreateRequest(
                "svc-no-url", "No URL", "ACTIVE", null, null));

        var results = healthMonitoringService.checkAllServices(true);
        assertThat(results).hasSize(7);

        assertThat(statusFor(results, "svc-up")).isEqualTo(ServiceHealthStatus.UP);
        assertThat(statusFor(results, "svc-degraded")).isEqualTo(ServiceHealthStatus.DEGRADED);
        assertThat(statusFor(results, "svc-unhealthy-503")).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(statusFor(results, "svc-timeout")).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(errorFor(results, "svc-timeout")).containsIgnoringCase("timed out");
        assertThat(statusFor(results, "svc-unreachable")).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(statusFor(results, "svc-redirect")).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(statusFor(results, "svc-no-url")).isEqualTo(ServiceHealthStatus.UNKNOWN);

        mockMvc.perform(get("/v1/health/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalServices").value(7))
                .andExpect(jsonPath("$.upCount").value(1))
                .andExpect(jsonPath("$.degradedCount").value(1))
                .andExpect(jsonPath("$.downCount").value(4))
                .andExpect(jsonPath("$.unknownCount").value(1));
    }

    @Test
    @DisplayName("Rejects service registration with unsafe cloud metadata URL")
    void rejectsUnsafeUrlOnRegistration() throws Exception {
        String body = """
                {
                  "serviceName": "unsafe-svc",
                  "serviceDescription": "Attempts SSRF",
                  "serviceStatus": "ACTIVE",
                  "healthCheckUrl": "http://169.254.169.254/latest/meta-data/"
                }
                """;

        mockMvc.perform(post("/v1/services")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    private ServiceHealthStatus statusFor(List<com.tracenest.health.dto.ServiceHealthResponse> list, String name) {
        return list.stream()
                .filter(s -> s.serviceName().equals(name))
                .findFirst()
                .orElseThrow()
                .healthStatus();
    }

    private String errorFor(List<com.tracenest.health.dto.ServiceHealthResponse> list, String name) {
        return list.stream()
                .filter(s -> s.serviceName().equals(name))
                .findFirst()
                .orElseThrow()
                .lastErrorMessage();
    }

    private int findClosedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private void writeJson(com.sun.net.httpserver.HttpExchange exchange, int code, String payload) throws IOException {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
