package com.tracenest.anomaly.algorithm;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.anomaly.model.BaselineStats;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * StatisticalBaselineCalculator – Computes moving averages, sample standard deviations,
 * Z-scores, and aligned deduplication keys with explicit insufficient-data guards.
 */
@Component
public class StatisticalBaselineCalculator {

    /**
     * Compute a statistical baseline from observed numeric values.
     * Null or non-finite values are excluded rather than treated as zero.
     */
    public BaselineStats calculateNumericBaseline(
            String serviceName,
            String operationName,
            List<Double> rawValues,
            double errorRatePercent,
            int minObservations
    ) {
        if (rawValues == null || rawValues.isEmpty()) {
            return BaselineStats.insufficient(serviceName, operationName, 0);
        }

        List<Double> valid = rawValues.stream()
                .filter(Objects::nonNull)
                .filter(Double::isFinite)
                .toList();

        int n = valid.size();
        if (n < Math.max(1, minObservations)) {
            return BaselineStats.insufficient(serviceName, operationName, n);
        }

        double sum = 0.0;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double val : valid) {
            sum += val;
            if (val < min) {
                min = val;
            }
            if (val > max) {
                max = val;
            }
        }
        double mean = sum / n;

        double varianceSum = 0.0;
        if (n >= 2) {
            for (double val : valid) {
                double diff = val - mean;
                varianceSum += diff * diff;
            }
        }
        double stdDev = n >= 2 ? Math.sqrt(varianceSum / (n - 1)) : 0.0;

        return new BaselineStats(
                serviceName,
                operationName,
                n,
                ExecutionTimeAnalyzer.roundToTwoDecimals(mean),
                ExecutionTimeAnalyzer.roundToTwoDecimals(stdDev),
                ExecutionTimeAnalyzer.roundToTwoDecimals(min),
                ExecutionTimeAnalyzer.roundToTwoDecimals(max),
                ExecutionTimeAnalyzer.roundToTwoDecimals(errorRatePercent),
                true
        );
    }

    /**
     * Compute Z-score using an effective standard-deviation floor so identical baseline
     * series (stdDev == 0) never divide by zero.
     */
    public double calculateZScore(
            double observed,
            double mean,
            double stdDev,
            double minStdDevFloor,
            double minRelativeFraction
    ) {
        double effectiveStdDev = Math.max(
                stdDev,
                Math.max(minStdDevFloor, Math.abs(mean) * minRelativeFraction)
        );
        if (effectiveStdDev <= 0.0) {
            return 0.0;
        }
        return ExecutionTimeAnalyzer.roundToTwoDecimals((observed - mean) / effectiveStdDev);
    }

    /**
     * Map an absolute Z-score magnitude to a severity tier.
     */
    public AnomalySeverity classifyByZScore(double absZScore) {
        if (absZScore >= 5.0) {
            return AnomalySeverity.CRITICAL;
        }
        if (absZScore >= 3.5) {
            return AnomalySeverity.HIGH;
        }
        if (absZScore >= 2.5) {
            return AnomalySeverity.MEDIUM;
        }
        return AnomalySeverity.LOW;
    }

    /**
     * Map observed error percentage and spike severity to an anomaly severity tier.
     */
    public AnomalySeverity classifyByErrorRate(double observedErrorRatePercent) {
        if (observedErrorRatePercent >= 50.0) {
            return AnomalySeverity.CRITICAL;
        }
        if (observedErrorRatePercent >= 30.0) {
            return AnomalySeverity.HIGH;
        }
        if (observedErrorRatePercent >= 15.0) {
            return AnomalySeverity.MEDIUM;
        }
        return AnomalySeverity.LOW;
    }

    /**
     * Build a deterministic deduplication key anchored to an aligned time bucket of the
     * underlying event timestamp, preventing duplicate alerts across repeated scheduler runs.
     */
    public String buildDeduplicationKey(
            AnomalyType type,
            String serviceName,
            String operationName,
            Instant eventTimestamp,
            int bucketMinutes
    ) {
        long bucketSeconds = Math.max(60L, bucketMinutes * 60L);
        long bucketIndex = (eventTimestamp != null ? eventTimestamp : Instant.EPOCH).getEpochSecond() / bucketSeconds;
        String normalizedOp = (operationName != null && !operationName.isBlank()) ? operationName : "*";
        String raw = "%s:%s:%s:%d".formatted(type.name(), serviceName, normalizedOp, bucketIndex);
        return raw.length() <= 255 ? raw : raw.substring(0, 255);
    }
}
