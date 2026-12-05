package com.tracenest.tracing.model;

/**
 * DemoTraceResponse – Response body for the demo traced endpoint.
 */
public record DemoTraceResponse(
        String status,
        String message,
        String traceId,
        String activeSpanId,
        String demoOperation
) {}
