package com.tracenest.anomaly.detector;

import com.tracenest.analysis.analyzer.ErrorAnalyzer;
import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.anomaly.algorithm.StatisticalBaselineCalculator;
import com.tracenest.anomaly.model.*;
import com.tracenest.entity.TraceEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

/**
 * ErrorRateAnomalyDetector – Monitors service failure rates against configurable
 * thresholds and historical baselines to catch sudden error-rate surges.
 */
@Component
@RequiredArgsConstructor
public class ErrorRateAnomalyDetector implements AnomalyDetector {

    private static final int MAX_RELATED_TRACES = 20;

    private final StatisticalBaselineCalculator calculator;
    private final ErrorAnalyzer errorAnalyzer;
    private final AnomalyDetectionProperties properties;

    @Override
    public List<DetectedAnomalyCandidate> detect(AnomalyDetectionContext context) {
        List<DetectedAnomalyCandidate> detected = new ArrayList<>();
        int minBaselineObs = properties.getBaseline().getMinObservations();
        AnomalyDetectionProperties.ErrorRate cfg = properties.getErrorRate();

        for (Map.Entry<String, List<TraceEntity>> entry : context.evaluationTracesByService().entrySet()) {
            String serviceName = entry.getKey();
            List<TraceEntity> evalTraces = entry.getValue();
            List<TraceEntity> baselineTraces = context.baselineTracesByService().getOrDefault(serviceName, List.of());

            if (evalTraces == null || evalTraces.size() < cfg.getMinEvaluationRequests()) {
                continue;
            }
            if (baselineTraces.size() < minBaselineObs) {
                continue;
            }

            long baselineErrors = baselineTraces.stream()
                    .filter(t -> errorAnalyzer.isFailedHttpStatus(t.getStatusCode()))
                    .count();
            double baselineErrorPct = errorAnalyzer.calculatePercentage(baselineErrors, baselineTraces.size());

            List<TraceEntity> failedEvalTraces = evalTraces.stream()
                    .filter(t -> errorAnalyzer.isFailedHttpStatus(t.getStatusCode()))
                    .toList();
            double observedErrorPct = errorAnalyzer.calculatePercentage(failedEvalTraces.size(), evalTraces.size());

            double absoluteIncrease = ExecutionTimeAnalyzer.roundToTwoDecimals(observedErrorPct - baselineErrorPct);
            boolean exceedsThreshold = observedErrorPct >= cfg.getThresholdPercent();
            boolean exceedsIncrease = absoluteIncrease >= cfg.getMinAbsoluteIncreasePercent();
            boolean exceedsMultiplier = baselineErrorPct == 0.0
                    || observedErrorPct >= baselineErrorPct * cfg.getSpikeMultiplier();

            if (exceedsThreshold && exceedsIncrease && exceedsMultiplier) {
                Instant eventTs = failedEvalTraces.stream()
                        .map(TraceEntity::getTimestamp)
                        .filter(Objects::nonNull)
                        .max(Instant::compareTo)
                        .orElse(context.referenceTime());

                String dedupKey = calculator.buildDeduplicationKey(
                        AnomalyType.HIGH_ERROR_RATE,
                        serviceName,
                        null,
                        eventTs,
                        properties.getBaseline().getDeduplicationBucketMinutes()
                );

                AnomalySeverity severity = calculator.classifyByErrorRate(observedErrorPct);
                List<String> failedTraceIds = failedEvalTraces.stream()
                        .map(TraceEntity::getTraceId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .limit(MAX_RELATED_TRACES)
                        .toList();

                String explanation = String.format(
                        "Service '%s' error rate surged to %.2f%% (%d/%d failed requests) vs. historical baseline %.2f%% (%d/%d failed).",
                        serviceName, observedErrorPct, failedEvalTraces.size(), evalTraces.size(),
                        baselineErrorPct, baselineErrors, baselineTraces.size()
                );

                detected.add(new DetectedAnomalyCandidate(
                        serviceName,
                        null,
                        AnomalyType.HIGH_ERROR_RATE,
                        severity,
                        observedErrorPct,
                        baselineErrorPct,
                        0.0,
                        absoluteIncrease,
                        "%",
                        eventTs,
                        dedupKey,
                        explanation,
                        failedTraceIds
                ));
            }
        }

        return detected;
    }
}
