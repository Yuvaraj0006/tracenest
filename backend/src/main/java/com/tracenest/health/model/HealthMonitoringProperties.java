package com.tracenest.health.model;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * HealthMonitoringProperties – Externalized configuration for microservice
 * health polling intervals, timeouts, concurrency limits, and URL security.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tracenest.health-monitoring")
public class HealthMonitoringProperties {

    private Scheduler scheduler = new Scheduler();
    private Http http = new Http();
    private Security security = new Security();
    private History history = new History();

    @Getter
    @Setter
    public static class Scheduler {
        private boolean enabled = true;
        private long fixedDelayMs = 30_000L;
        private long initialDelayMs = 10_000L;
    }

    @Getter
    @Setter
    public static class Http {
        private int connectTimeoutMs = 3_000;
        private int readTimeoutMs = 5_000;
        private int maxConcurrency = 5;
    }

    @Getter
    @Setter
    public static class Security {
        /** Explicit opt-in required for localhost/loopback targets (disabled by default outside local dev). */
        private boolean allowLocalhost = false;
        /** Optional mode for trusted/internal deployments allowing non-private public HTTP/HTTPS hosts without allowlisting. */
        private boolean allowPublicHosts = false;
        /** Explicit allowlist of permitted service hostnames, IPs, wildcard suffixes (*.example.com), or host:port entries. */
        private List<String> allowedHosts = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class History {
        /** Days to retain persisted health_check_records (default: 7 days). */
        private int retentionDays = 7;
        /** Scheduled cleanup interval in milliseconds (default: 1 hour). */
        private long cleanupFixedDelayMs = 3_600_000L;
    }
}
