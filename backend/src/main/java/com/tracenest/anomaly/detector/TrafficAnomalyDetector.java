package com.tracenest.anomaly.detector;

import com.tracenest.anomaly.algorithm.StatisticalBaselineCalculator;
import com.tracenest.anomaly.model.*;
import com.tracenest.entity.TraceEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * TrafficAnomalyDetector – Detects abnormal request-volume spikes and unexpected traffic drops
 * by comparing time-bucketed request rates without treating pre-start gaps as zeros.
 */
@Component
@RequiredArgsConstructor
public class TrafficAnomalyDetector implements AnomalyDetector {

    private static final int MAX_RELATED_TRACES = 20;

    private final StatisticalBaselineCalculator calculator;
    private final AnomalyDetectionProperties properties;

    @Override
    public List<DetectedAnomalyCandidate> detect(AnomalyDetectionContext context) {
        List<DetectedAnomalyCandidate> detected = new ArrayList<>();
        AnomalyDetectionProperties.Baseline baseCfg = properties.getBaseline();
        AnomalyDetectionProperties.Traffic cfg = properties.getTraffic();

        long bucketMillis = Math.max(60_000L, Duration.ofMinutes(baseCfg.getTrafficBucketMinutes()).toMillis());
        long evalEndMs = context.referenceTime().toEpochMilli();
        long evalStartMs = context.evaluationStart().toEpochMilli();

        for (String serviceName : context.allObservedServices()) {
            List<TraceEntity> baselineTraces = context.baselineTracesByService().getOrDefault(serviceName, List.of());
            List<TraceEntity> evalTraces = context.evaluationTracesByService().getOrDefault(serviceName, List.of());

            if (baselineTraces.size() < baseCfg.getMinObservations()) {
                continue;
            }

            // Align historical buckets backward from evaluationStart, starting only from the service's
            // first observed request so missing pre-launch time intervals are never treated as zero traffic.
            Instant firstObserved = baselineTraces.stream()
                    .map(TraceEntity::getTimestamp)
                    .filter(Objects::nonNull)
                    .min(Instant::compareTo)
                    .orElse(null);
            if (firstObserved == null) {
                continue;
            }

            long firstObservedMs = firstObserved.toEpochMilli();
            if (firstObservedMs >= evalStartMs) {
                continue;
            }

            int bucketCount = (int) ((evalStartMs - firstObservedMs) / bucketMillis) + 1;
            if (bucketCount < baseCfg.getMinTrafficBuckets()) {
                continue;
            }

            long[] counts = new long[bucketCount];
            long earliestBucketStartMs = evalStartMs - (bucketCount * bucketMillis);

            for (TraceEntity trace : baselineTraces) {
                if (trace.getTimestamp() == null) {
                    continue;
                }
                long tsMs = trace.getTimestamp().toEpochMilli();
                if (tsMs < earliestBucketStartMs || tsMs >= evalStartMs) {
                    continue;
                }
                int idx = (int) ((tsMs - earliestBucketStartMs) / bucketMillis);
                if (idx >= 0 && idx < bucketCount) {
                    counts[idx]++;
                }
            }

            List<Double> bucketVolumes = new ArrayList<>(bucketCount);
            for (long c : counts) {
                bucketVolumes.add((double) c);
            }

            BaselineStats baseline = calculator.calculateNumericBaseline(
                    serviceName, null, bucketVolumes, 0.0, baseCfg.getMinTrafficBuckets()
            );
            if (!baseline.sufficient() || baseline.movingAverage() < cfg.getMinBaselineMeanPerBucket()) {
                continue;
            }

            // Scale evaluation count proportionally if evaluationWindow differs from bucketMinutes
            long evalWidthMs = Math.max(60_000L, evalEndMs - evalStartMs);
            double observedPerBucket = evalTraces.size() * ((double) bucketMillis / evalWidthMs);

            double zScore = calculator.calculateZScore(
                    observedPerBucket,
                    baseline.movingAverage(),
                    baseline.standardDeviation(),
                    cfg.getMinStdDevFloor(),
                    cfg.getMinRelativeStdDevFraction()
            );

            boolean isSpike = zScore >= cfg.getZScoreThreshold()
                    && observedPerBucket >= baseline.movingAverage() * cfg.getSpikeMinMultiplier();
            boolean isDrop = zScore <= -cfg.getZScoreThreshold()
                    && observedPerBucket <= baseline.movingAverage() * cfg.getDropMaxFraction();

            if (!isSpike && !isDrop) {
                continue;
            }

            AnomalyType type = isSpike ? AnomalyType.TRAFFIC_SPIKE : AnomalyType.TRAFFIC_DROP;
            AnomalySeverity severity = calculator.classifyByZScore(Math.abs(zScore));

            Instant eventTs = evalTraces.stream()
                    .map(TraceEntity::getTimestamp)
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo)
                    .orElse(context.referenceTime());

            String dedupKey = calculator.buildDeduplicationKey(
                    type, serviceName, null, eventTs, baseCfg.getDeduplicationBucketMinutes()
            );

            List<String> relatedTraceIds = evalTraces.stream()
                    .map(TraceEntity::getTraceId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .limit(MAX_RELATED_TRACES)
                    .toList();

            String directionWord = isSpike ? "spiked" : "dropped";
            String explanation = String.format(
                    "Service '%s' request volume %s to %.2f req/%dm (baseline mean %.2f req/%dm, stdDev %.2f, Z=%.2f across %d historical intervals).",
                    serviceName, directionWord, observedPerBucket, baseCfg.getTrafficBucketMinutes(),
                    baseline.movingAverage(), baseCfg.getTrafficBucketMinutes(),
                    baseline.standardDeviation(), zScore, baseline.sampleCount()
            );

            detected.add(new DetectedAnomalyCandidate(
                    serviceName,
                    null,
                    type,
                    severity,
                    observedPerBucket,
                    baseline.movingAverage(),
                    baseline.standardDeviation(),
                    zScore,
                    "requests/" + baseCfg.getTrafficBucketMinutes() + "m",
                    eventTs,
                    dedupKey,
                    explanation,
                    relatedTraceIds
            ));
        }

        return detected;
    }
}
