package com.tracenest.analysis.controller;

import com.tracenest.analysis.dto.AnalyticsSummaryResponse;
import com.tracenest.analysis.dto.LatencyAnalyticsResponse;
import com.tracenest.analysis.service.AnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AnalyticsController – High-level platform analytics endpoints consumed by the dashboard.
 */
@RestController
@RequestMapping("/v1/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/summary")
    public ResponseEntity<AnalyticsSummaryResponse> getSummary() {
        return ResponseEntity.ok(analyticsService.getSummary());
    }

    @GetMapping("/latency")
    public ResponseEntity<LatencyAnalyticsResponse> getLatency() {
        return ResponseEntity.ok(analyticsService.getLatency());
    }
}
