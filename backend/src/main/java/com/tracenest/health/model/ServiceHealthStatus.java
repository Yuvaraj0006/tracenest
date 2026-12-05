package com.tracenest.health.model;

/**
 * ServiceHealthStatus – Operational health states tracked for registered microservices.
 */
public enum ServiceHealthStatus {
    /** Health check probe succeeded and reported healthy operation. */
    UP,
    /** Service is unreachable, timed out, or failed its health probe. */
    DOWN,
    /** Service responded but reported degraded or impaired condition. */
    DEGRADED,
    /** Service has not yet been probed or has no valid health-check endpoint configured. */
    UNKNOWN
}
