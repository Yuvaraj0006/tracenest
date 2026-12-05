package com.tracenest.alert.model;

/**
 * AlertConditionType – Supported telemetry and health conditions evaluated by alert rules.
 */
public enum AlertConditionType {
    /** Triggers when a monitored service health status is DOWN. */
    SERVICE_DOWN,
    /** Triggers when a monitored service health status is DEGRADED. */
    SERVICE_DEGRADED,
    /** Triggers when a service health-check response latency meets or exceeds threshold (ms). */
    HIGH_SERVICE_RESPONSE_TIME,
    /** Triggers when trace HTTP error rate (%) meets or exceeds threshold (%). */
    HIGH_ERROR_RATE,
    /** Triggers when average request latency (ms) meets or exceeds threshold (ms). */
    HIGH_REQUEST_LATENCY,
    /** Triggers when recent unresolved CRITICAL anomalies exist from the Anomaly Detection Engine. */
    CRITICAL_ANOMALY
}
