package com.tracenest.anomaly.detector;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.anomaly.algorithm.StatisticalBaselineCalculator;
import com.tracenest.anomaly.model.*;
import com.tracenest.entity.TraceEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

/**
 * LatencyAnomalyDetector – Detects sudden service response-time spikes using
 * moving average, sample standard deviation, and Z-score analysis.
 */
@Component
@RequiredArgsConstructor
public class LatencyAnomalyDetector implements AnomalyDetector {

    private static final int MAX_RELATED_TRACES = 20;

    private final StatisticalBaselineCalculator calculator;
    private final AnomalyDetectionProperties properties;

    @Override
    public List<DetectedAnomalyCandidate> detect(AnomalyDetectionContext context) {
        List<DetectedAnomalyCandidate> detected = new ArrayList<>();
        int minObservations = properties.getBaseline().getMinObservations();
        AnomalyDetectionProperties.Latency cfg = properties.getLatency();

        for (Map.Entry<String, List<TraceEntity>> entry : context.evaluationTracesByService().entrySet()) {
            String serviceName = entry.getKey();
            List<TraceEntity> evalTraces = entry.getValue();
            if (evalTraces == null || evalTraces.isEmpty()) {
                continue;
            }

            List<TraceEntity> historical = context.baselineTracesByService().getOrDefault(serviceName, List.of());
            List<TraceEntity> baselineSource = historical;
            List<TraceEntity> targetEvalTraces = evalTraces;

            // Trailing fallback for newly started services with enough prior samples in the current window
            if (baselineSource.size() < minObservations && evalTraces.size() > minObservations) {
                int splitIdx = evalTraces.size() - 1;
                baselineSource = evalTraces.subList(0, splitIdx);
                targetEvalTraces = evalTraces.subList(splitIdx, evalTraces.size());
            }

            List<Double> baselineDurations = baselineSource.stream()
                    .map(TraceEntity::getDurationMs)
                    .filter(Objects::nonNull)
                    .filter(d -> d >= 0)
                    .map(Long::doubleValue)
                    .toList();

            BaselineStats baseline = calculator.calculateNumericBaseline(
                    serviceName, null, baselineDurations, 0.0, minObservations
            );
            if (!baseline.sufficient()) {
                continue;
            }

            // Evaluate recent traces and group anomalous events by deduplication bucket
            Map<String, List<TraceEntity>> spikesByDedupKey = new LinkedHashMap<>();
            Map<String, Double> peakZScoreByKey = new LinkedHashMap<>();
            Map<String, Double> peakDurationByKey = new LinkedHashMap<>();

            for (TraceEntity trace : targetEvalTraces) {
                if (trace.getDurationMs() == null || trace.getDurationMs() < 0) {
                    continue;
                }
                double observedMs = trace.getDurationMs().doubleValue();
                double delta = observedMs - baseline.movingAverage();
                if (delta < cfg.getMinAbsoluteDeltaMs()) {
                    continue;
                }

                double zScore = calculator.calculateZScore(
                        observedMs,
                        baseline.movingAverage(),
                        baseline.standardDeviation(),
                        cfg.getMinStdDevFloorMs(),
                        cfg.getMinRelativeStdDevFraction()
                );

                if (zScore >= cfg.getZScoreThreshold()) {
                    Instant eventTs = trace.getTimestamp() != null ? trace.getTimestamp() : context.referenceTime();
                    String dedupKey = calculator.buildDeduplicationKey(
                            AnomalyType.LATENCY_SPIKE,
                            serviceName,
                            null,
                            eventTs,
                            properties.getBaseline().getDeduplicationBucketMinutes()
                    );
                    spikesByDedupKey.computeIfAbsent(dedupKey, k -> new ArrayList<>()).add(trace);
                    peakZScoreByKey.merge(dedupKey, zScore, Math::max);
                    peakDurationByKey.merge(dedupKey, observedMs, Math::max);
                }
            }

            for (Map.Entry<String, List<TraceEntity>> spikeGroup : spikesByDedupKey.entrySet()) {
                String dedupKey = spikeGroup.getKey();
                List<TraceEntity> anomalousTraces = spikeGroup.getValue();
                double maxDuration = peakDurationByKey.get(dedupKey);
                double maxZScore = peakZScoreByKey.get(dedupKey);
                AnomalySeverity severity = calculator.classifyByZScore(maxZScore);

                Instant latestTs = anomalousTraces.stream()
                        .map(TraceEntity::getTimestamp)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(context.referenceTime());

                List<String> relatedTraceIds = anomalousTraces.stream()
                        .map(TraceEntity::getTraceId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .limit(MAX_RELATED_TRACES)
                        .toList();

                String explanation = String.format(
                        "Service '%s' response time spiked to %.2f ms (baseline mean %.2f ms, stdDev %.2f ms, Z=%.2f across %d historical observations).",
                        serviceName, maxDuration, baseline.movingAverage(), baseline.standardDeviation(),
                        maxZScore, baseline.sampleCount()
                );

                detected.add(new DetectedAnomalyCandidate(
                        serviceName,
                        null,
                        AnomalyType.LATENCY_SPIKE,
                        severity,
                        ExecutionTimeAnalyzer.roundToTwoDecimals(maxDuration),
                        baseline.movingAverage(),
                        baseline.standardDeviation(),
                        maxZScore,
                        "ms",
                        latestTs,
                        dedupKey,
                        explanation,
                        relatedTraceIds
                ));
            }
        }

        return detected;
    }
}
