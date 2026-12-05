package com.tracenest.health.client;

import com.tracenest.health.model.HealthProbeResult;

/**
 * ServiceHealthProbeClient – Abstraction for probing a registered service health endpoint.
 */
public interface ServiceHealthProbeClient {

    /**
     * Executes a single bounded health check against the given validated URL.
     *
     * @param targetUrl the service URL or health-check endpoint
     * @return the probe result including status, latency, timestamp, and optional sanitized error
     */
    HealthProbeResult probe(String targetUrl);
}
