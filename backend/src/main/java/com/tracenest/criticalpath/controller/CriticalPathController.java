package com.tracenest.criticalpath.controller;

import com.tracenest.criticalpath.dto.BottleneckAnalysisResponse;
import com.tracenest.criticalpath.dto.CriticalPathResponse;
import com.tracenest.criticalpath.service.CriticalPathAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CriticalPathController – REST endpoints exposing critical execution path and
 * bottleneck latency attribution for distributed traces.
 */
@RestController
@RequestMapping("/v1/analysis/traces")
@RequiredArgsConstructor
public class CriticalPathController {

    private final CriticalPathAnalysisService criticalPathAnalysisService;

    /**
     * Retrieve the critical execution path for a distributed trace.
     *
     * @param traceId distributed trace identifier
     * @return 200 OK with critical path spans, durations, and diagnostics
     */
    @GetMapping("/{traceId}/critical-path")
    public ResponseEntity<CriticalPathResponse> getCriticalPath(@PathVariable String traceId) {
        return ResponseEntity.ok(criticalPathAnalysisService.analyzeCriticalPath(traceId));
    }

    /**
     * Retrieve identified operation and service latency bottlenecks for a distributed trace.
     *
     * @param traceId distributed trace identifier
     * @return 200 OK with ranked bottleneck operations, service latency contributors, and parallel breakdown
     */
    @GetMapping("/{traceId}/bottlenecks")
    public ResponseEntity<BottleneckAnalysisResponse> getBottlenecks(@PathVariable String traceId) {
        return ResponseEntity.ok(criticalPathAnalysisService.analyzeBottlenecks(traceId));
    }
}
