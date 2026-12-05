package com.tracenest.anomaly.model;

/**
 * AnomalyType – Categories of anomalous microservice behavior detected by TraceNest.
 */
public enum AnomalyType {
    LATENCY_SPIKE,
    HIGH_ERROR_RATE,
    TRAFFIC_SPIKE,
    TRAFFIC_DROP,
    SPAN_DURATION_ANOMALY
}
