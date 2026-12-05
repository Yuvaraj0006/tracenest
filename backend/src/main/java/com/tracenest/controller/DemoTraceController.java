package com.tracenest.controller;

import com.tracenest.tracing.model.DemoTraceResponse;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * DemoTraceController – Demonstrates automated OpenTelemetry HTTP request tracing
 * and explicit child span creation.
 */
@RestController
@RequestMapping("/v1/demo")
@RequiredArgsConstructor
public class DemoTraceController {

    private final Tracer tracer;

    /**
     * Executes a traced operation producing parent HTTP server span and a nested child span.
     *
     * @return 200 OK with trace correlation metadata
     */
    @GetMapping("/trace")
    public ResponseEntity<DemoTraceResponse> generateDemoTrace() {
        // Execute a demonstrable child operation with its own span
        Span childSpan = tracer.nextSpan().name("demo-calculation-task").start();
        try (Tracer.SpanInScope ws = tracer.withSpan(childSpan)) {
            childSpan.tag("demo.component", "trace-engine");
            childSpan.tag("demo.type", "synthetic");
            // Perform basic in-memory demonstration work
            int computeResult = 42 * 2;
            childSpan.event("calculation-finished: " + computeResult);
        } finally {
            childSpan.end();
        }

        String activeTraceId = tracer.currentSpan() != null
                ? tracer.currentSpan().context().traceId()
                : "auto-generated";

        String activeSpanId = tracer.currentSpan() != null
                ? tracer.currentSpan().context().spanId()
                : "active";

        DemoTraceResponse response = new DemoTraceResponse(
                "SUCCESS",
                "Demonstration trace generated and observed successfully",
                activeTraceId,
                activeSpanId,
                "demo-calculation-task"
        );

        return ResponseEntity.ok(response);
    }
}
