package com.tracenest.anomaly.model;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AnomalyDetectionProperties – Externalized thresholds, time windows, and scheduler
 * settings for TraceNest's statistical anomaly detection engine.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tracenest.anomaly")
public class AnomalyDetectionProperties {

    private Scheduler scheduler = new Scheduler();
    private Baseline baseline = new Baseline();
    private Latency latency = new Latency();
    private ErrorRate errorRate = new ErrorRate();
    private Traffic traffic = new Traffic();
    private SpanDuration spanDuration = new SpanDuration();

    @Getter
    @Setter
    public static class Scheduler {
        private boolean enabled = true;
        private long fixedDelayMs = 60_000L;
        private long initialDelayMs = 15_000L;
    }

    @Getter
    @Setter
    public static class Baseline {
        private int windowMinutes = 60;
        private int evaluationWindowMinutes = 5;
        private int trafficBucketMinutes = 5;
        private int minObservations = 5;
        private int minTrafficBuckets = 3;
        private int deduplicationBucketMinutes = 15;
    }

    @Getter
    @Setter
    public static class Latency {
        private double zScoreThreshold = 2.0;
        private double minStdDevFloorMs = 1.0;
        private double minRelativeStdDevFraction = 0.05;
        private double minAbsoluteDeltaMs = 20.0;
    }

    @Getter
    @Setter
    public static class ErrorRate {
        private double thresholdPercent = 10.0;
        private double spikeMultiplier = 2.0;
        private double minAbsoluteIncreasePercent = 5.0;
        private int minEvaluationRequests = 3;
    }

    @Getter
    @Setter
    public static class Traffic {
        private double zScoreThreshold = 2.0;
        private double minStdDevFloor = 1.0;
        private double minRelativeStdDevFraction = 0.10;
        private double spikeMinMultiplier = 1.5;
        private double dropMaxFraction = 0.5;
        private double minBaselineMeanPerBucket = 3.0;
    }

    @Getter
    @Setter
    public static class SpanDuration {
        private double zScoreThreshold = 2.5;
        private double minStdDevFloorMs = 1.0;
        private double minRelativeStdDevFraction = 0.05;
        private double minAbsoluteDeltaMs = 20.0;
    }
}
