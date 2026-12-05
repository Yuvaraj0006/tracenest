package com.tracenest.alert.model;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AlertingProperties – Externalized configuration for TraceNest alert evaluation,
 * lookback windows, and optional webhook delivery.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tracenest.alerting")
public class AlertingProperties {

    private Scheduler scheduler = new Scheduler();
    private Evaluation evaluation = new Evaluation();
    private Webhook webhook = new Webhook();

    @Getter
    @Setter
    public static class Scheduler {
        private boolean enabled = true;
        private long fixedDelayMs = 15_000L;
        private long initialDelayMs = 12_000L;
    }

    @Getter
    @Setter
    public static class Evaluation {
        private int traceWindowMinutes = 15;
        private int anomalyLookbackMinutes = 30;
        /** Exclude registered demo services from health-check alert rules by default. */
        private boolean includeDemoServices = false;
    }

    @Getter
    @Setter
    public static class Webhook {
        /** Disabled unless explicitly enabled and supplied a validated endpoint via ALERT_WEBHOOK_URL. */
        private boolean enabled = false;
        private String url = "";
        private int timeoutMs = 3_000;
    }
}
