package com.tracenest.controller;

import com.tracenest.tracing.collector.DemoDataCleanupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes demo-data inspection and selective deletion (`DELETE /api/v1/demo/data`)
 * so only `demo=true` telemetry and derived demo artifacts can be cleared cleanly.
 */
@RestController
@RequestMapping("/v1/demo")
@RequiredArgsConstructor
public class DemoDataController {

    private final DemoDataCleanupService demoDataCleanupService;

    @GetMapping("/status")
    public ResponseEntity<DemoDataCleanupService.DemoStatusResponse> getDemoStatus() {
        return ResponseEntity.ok(demoDataCleanupService.getStatus());
    }

    @DeleteMapping("/data")
    public ResponseEntity<DemoDataCleanupService.DemoCleanupResponse> clearDemoData() {
        return ResponseEntity.ok(demoDataCleanupService.deleteOnlyDemoData());
    }
}
