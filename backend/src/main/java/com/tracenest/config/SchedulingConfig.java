package com.tracenest.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SchedulingConfig – Enables Spring task scheduling when anomaly detection scheduling is active.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "tracenest.anomaly.scheduler.enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class SchedulingConfig {
}
