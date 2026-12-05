package com.tracenest.anomaly.detector;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.anomaly.algorithm.StatisticalBaselineCalculator;
import com.tracenest.anomaly.detector.AnomalyDetectionContext.ServiceOperationKey;
import com.tracenest.anomaly.model.*;
import com.tracenest.entity.SpanEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

/**
 * SpanDurationAnomalyDetector – Detects operation-specific span execution spikes
 * grouped strictly by (serviceName, operationName) to avoid mixing unrelated workloads.
 */
@Component
@RequiredArgsConstructor
public class SpanDurationAnomalyDetector implements AnomalyDetector {

    private static final int MAX_RELATED_TRACES = 20;

    private final StatisticalBaselineCalculator calculator;
    private final AnomalyDetectionProperties properties;

    @Override
    public List<DetectedAnomalyCandidate> detect(AnomalyDetectionContext context) {
        List<DetectedAnomalyCandidate> detected = new ArrayList<>();
        int minObservations = properties.getBaseline().getMinObservations();
        AnomalyDetectionProperties.SpanDuration cfg = properties.getSpanDuration();

        for (Map.Entry<ServiceOperationKey, List<SpanEntity>> entry : context.evaluationSpansByOperation().entrySet()) {
            ServiceOperationKey key = entry.getKey();
            List<SpanEntity> evalSpans = entry.getValue();
            if (evalSpans == null || evalSpans.isEmpty()) {
                continue;
            }

            List<SpanEntity> baselineSource = context.baselineSpansByOperation().getOrDefault(key, List.of());
            List<SpanEntity> targetEvalSpans = evalSpans;

            if (baselineSource.size() < minObservations && evalSpans.size() > minObservations) {
                int splitIdx = evalSpans.size() - 1;
                baselineSource = evalSpans.subList(0, splitIdx);
                targetEvalSpans = evalSpans.subList(splitIdx, evalSpans.size());
            }

            List<Double> baselineDurations = baselineSource.stream()
                    .map(SpanEntity::getDurationMs)
                    .filter(Objects::nonNull)
                    .filter(d -> d >= 0)
                    .map(Long::doubleValue)
                    .toList();

            BaselineStats baseline = calculator.calculateNumericBaseline(
                    key.serviceName(), key.operationName(), baselineDurations, 0.0, minObservations
            );
            if (!baseline.sufficient()) {
                continue;
            }

            Map<String, List<SpanEntity>> spikesByDedupKey = new LinkedHashMap<>();
            Map<String, Double> peakZByKey = new LinkedHashMap<>();
            Map<String, Double> peakDurByKey = new LinkedHashMap<>();

            for (SpanEntity span : targetEvalSpans) {
                if (span.getDurationMs() == null || span.getDurationMs() < 0) {
                    continue;
                }
                double observedMs = span.getDurationMs().doubleValue();
                if (observedMs - baseline.movingAverage() < cfg.getMinAbsoluteDeltaMs()) {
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
                    Instant eventTs = span.getStartTime() != null ? span.getStartTime() : context.referenceTime();
                    String dedupKey = calculator.buildDeduplicationKey(
                            AnomalyType.SPAN_DURATION_ANOMALY,
                            key.serviceName(),
                            key.operationName(),
                            eventTs,
                            properties.getBaseline().getDeduplicationBucketMinutes()
                    );
                    spikesByDedupKey.computeIfAbsent(dedupKey, k -> new ArrayList<>()).add(span);
                    peakZByKey.merge(dedupKey, zScore, Math::max);
                    peakDurByKey.merge(dedupKey, observedMs, Math::max);
                }
            }

            for (Map.Entry<String, List<SpanEntity>> spikeGroup : spikesByDedupKey.entrySet()) {
                String dedupKey = spikeGroup.getKey();
                List<SpanEntity> anomalousSpans = spikeGroup.getValue();
                double maxDuration = peakDurByKey.get(dedupKey);
                double maxZScore = peakZByKey.get(dedupKey);
                AnomalySeverity severity = calculator.classifyByZScore(maxZScore);

                Instant latestTs = anomalousSpans.stream()
                        .map(SpanEntity::getStartTime)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(context.referenceTime());

                List<String> relatedTraceIds = anomalousSpans.stream()
                        .map(SpanEntity::getTraceId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .limit(MAX_RELATED_TRACES)
                        .toList();

                String explanation = String.format(
                        "Operation '%s' in service '%s' ran in %.2f ms (baseline mean %.2f ms, stdDev %.2f ms, Z=%.2f across %d spans).",
                        key.operationName(), key.serviceName(), maxDuration,
                        baseline.movingAverage(), baseline.standardDeviation(), maxZScore, baseline.sampleCount()
                );

                detected.add(new DetectedAnomalyCandidate(
                        key.serviceName(),
                        key.operationName(),
                        AnomalyType.SPAN_DURATION_ANOMALY,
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
