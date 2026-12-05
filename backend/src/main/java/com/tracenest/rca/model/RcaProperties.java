package com.tracenest.rca.model;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RcaProperties – Externalized configuration for anomaly correlation windows,
 * trace sampling bounds, and evidence confidence thresholds.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tracenest.rca")
public class RcaProperties {

    private int correlationWindowMinutes = 15;
    private int incidentBucketMinutes = 15;
    private int maxTracesToInvestigate = 15;
    private double minConclusiveScore = 35.0;
}
