package com.tracenest.anomaly.model;

/**
 * BaselineStats – Statistical baseline summary computed from historical observations
 * for a single service or (service, operation) scope.
 */
public record BaselineStats(
        String serviceName,
        String operationName,
        int sampleCount,
        double movingAverage,
        double standardDeviation,
        double minObserved,
        double maxObserved,
        double errorRatePercent,
        boolean sufficient
) {
    public static BaselineStats insufficient(String serviceName, String operationName, int sampleCount) {
        return new BaselineStats(
                serviceName,
                operationName,
                sampleCount,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false
        );
    }
}
