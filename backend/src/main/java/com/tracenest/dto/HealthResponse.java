package com.tracenest.dto;

/**
 * HealthResponse – Immutable response payload for the health check endpoint.
 *
 * <p>Uses a Java 21 record for concise, immutable data transfer.
 * Jackson serialises record components to JSON automatically.</p>
 *
 * <p>Example JSON output:
 * <pre>
 * {
 *   "application": "TraceNest",
 *   "status": "UP",
 *   "message": "TraceNest backend is running successfully"
 * }
 * </pre>
 * </p>
 */
public record HealthResponse(
        String application,
        String status,
        String message
) {

    /** Factory method – returns the standard "UP" response. */
    public static HealthResponse up() {
        return new HealthResponse(
                "TraceNest",
                "UP",
                "TraceNest backend is running successfully"
        );
    }
}
