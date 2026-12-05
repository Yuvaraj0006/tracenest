package com.tracenest.anomaly.controller;

import com.tracenest.anomaly.dto.DetectionRunResponse;
import com.tracenest.anomaly.service.AnomalyDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes manual anomaly detection execution (`POST /api/v1/anomalies/detect`).
 */
@RestController
@RequestMapping("/v1/anomalies")
@RequiredArgsConstructor
public class AnomalyDetectionController {

    private final AnomalyDetectionService anomalyDetectionService;

    @PostMapping("/detect")
    public ResponseEntity<DetectionRunResponse> triggerDetection() {
        return ResponseEntity.ok(anomalyDetectionService.runDetection());
    }
}
