package com.tracenest.controller;

import com.tracenest.dto.HealthResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HealthController – Provides the application health check endpoint.
 *
 * <p>Endpoint: {@code GET /api/v1/health}</p>
 *
 * <p>Returns a structured JSON payload confirming the backend service is
 * reachable and running. This controller does NOT perform database or
 * downstream connectivity checks (those are delegated to Spring Actuator
 * at {@code /actuator/health}).</p>
 *
 * <p>The servlet context-path ({@code /api}) is configured in
 * {@code application.yml}, so this controller only declares {@code /v1/health}.</p>
 */
@RestController
@RequestMapping("/v1/health")
public class HealthController {

    /**
     * Returns the application health status.
     *
     * @return {@code 200 OK} with {@link HealthResponse} JSON body
     */
    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(HealthResponse.up());
    }
}
