package com.tracenest.rca.engine;

import com.tracenest.analysis.analyzer.ExecutionTimeAnalyzer;
import com.tracenest.rca.model.CandidateMetrics;
import com.tracenest.rca.model.RcaProperties;
import com.tracenest.rca.model.ScoredRootCauseCandidate;
import com.tracenest.rca.model.TraceEvidenceBundle;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * RootCauseScoringEngine – Ranks candidate root causes using a transparent, deterministic
 * 5-factor weighted evidence model (max 100 points, capped at 0.95 confidence).
 *
 * <p><b>Evidence Scoring Formula (0–100):</b></p>
 * <ul>
 *   <li><b>Critical Path Contribution (0–30 pts):</b> {@code 30 * min(1, avgCriticalSharePct / 80)}</li>
 *   <li><b>Latency Deviation (0–20 pts):</b> {@code 20 * min(1, maxZScore / 6)} (or duration/baseline ratio)</li>
 *   <li><b>Error Evidence (0–25 pts):</b> Leaf error spans earn up to 25 pts; upstream caller errors
 *       with failing downstream children are discounted to 8 pts to prioritize the failing dependency.</li>
 *   <li><b>Multi-Anomaly Correlation (0–15 pts):</b> {@code min(15, distinctAnomalyTypes * 5)}</li>
 *   <li><b>Cross-Trace Recurrence (0–10 pts):</b> {@code 10 * min(1, anomalousTraces / inspectedTraces)}
 *       (conservatively capped at 4 pts when only 1 trace was examined)</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class RootCauseScoringEngine {

    public static final double WEIGHT_CRITICAL_PATH = 30.0;
    public static final double WEIGHT_LATENCY_DEVIATION = 20.0;
    public static final double WEIGHT_ERROR_EVIDENCE = 25.0;
    public static final double WEIGHT_CORRELATION = 15.0;
    public static final double WEIGHT_RECURRENCE = 10.0;
    public static final double MAX_CONFIDENCE_CAP = 0.95;

    private final RcaProperties properties;

    /**
     * Score and rank all candidate (serviceName, operationName) pairs in descending order of evidence strength.
     */
    public List<ScoredRootCauseCandidate> scoreAndRank(TraceEvidenceBundle bundle) {
        int inspectedTraceCount = bundle.examinedTraceIds().size();
        if (bundle.candidatesByKey().isEmpty()) {
            return List.of();
        }

        return bundle.candidatesByKey().values().stream()
                .map(candidate -> scoreCandidate(candidate, inspectedTraceCount))
                .sorted(Comparator.comparingDouble(ScoredRootCauseCandidate::totalScore).reversed()
                        .thenComparingInt(ScoredRootCauseCandidate::leafErrorCount).reversed()
                        .thenComparingDouble(ScoredRootCauseCandidate::avgCriticalPathSharePct).reversed()
                        .thenComparing(ScoredRootCauseCandidate::serviceName))
                .toList();
    }

    /**
     * Determine whether the top-ranked candidate possesses enough corroborating evidence
     * to justify a conclusive root cause hypothesis.
     */
    public boolean isConclusive(ScoredRootCauseCandidate topCandidate, TraceEvidenceBundle bundle) {
        if (topCandidate == null) {
            return false;
        }
        if (bundle.examinedTraceIds().isEmpty()) {
            return false;
        }
        return topCandidate.totalScore() >= properties.getMinConclusiveScore();
    }

    private ScoredRootCauseCandidate scoreCandidate(CandidateMetrics m, int inspectedTraceCount) {
        double avgCpPct = m.averageCriticalPathSharePct();
        double cpScore = WEIGHT_CRITICAL_PATH * Math.min(1.0, avgCpPct / 80.0);

        double latScore = 0.0;
        if (m.getMaxAnomalyZScore() > 0.0) {
            latScore = WEIGHT_LATENCY_DEVIATION * Math.min(1.0, m.getMaxAnomalyZScore() / 6.0);
        } else if (m.getExpectedBaselineMs() > 0.0 && m.getMaxObservedDurationMs() > m.getExpectedBaselineMs()) {
            double excessRatio = (m.getMaxObservedDurationMs() / m.getExpectedBaselineMs()) - 1.0;
            latScore = WEIGHT_LATENCY_DEVIATION * Math.min(1.0, excessRatio / 4.0);
        }

        double errScore = 0.0;
        if (m.getLeafErrorSpanCount() > 0) {
            double leafRatio = m.getTotalSpanObservations() > 0
                    ? (double) m.getLeafErrorSpanCount() / m.getTotalSpanObservations()
                    : 1.0;
            errScore = 15.0 + 10.0 * Math.min(1.0, leafRatio);
        } else if (m.getPropagatedErrorSpanCount() > 0) {
            // Propagated caller failure: lower weight so downstream failing dependency outranks caller
            errScore = 8.0;
        } else if (m.getCorrelatedAnomalyTypes().contains("HIGH_ERROR_RATE") && inspectedTraceCount > 0) {
            errScore = 15.0;
        }

        double corrScore = Math.min(WEIGHT_CORRELATION, m.getCorrelatedAnomalyTypes().size() * 5.0);

        double recScore = 0.0;
        int anomalousTraces = m.getBottleneckOrErrorTraceIds().size();
        if (inspectedTraceCount == 1 && anomalousTraces >= 1) {
            recScore = 4.0;
        } else if (inspectedTraceCount >= 2 && anomalousTraces > 0) {
            recScore = WEIGHT_RECURRENCE * Math.min(1.0, (double) anomalousTraces / inspectedTraceCount);
        }

        double total = ExecutionTimeAnalyzer.roundToTwoDecimals(cpScore + latScore + errScore + corrScore + recScore);
        double confidence = Math.min(MAX_CONFIDENCE_CAP, ExecutionTimeAnalyzer.roundToTwoDecimals(total / 100.0));

        return new ScoredRootCauseCandidate(
                m.getServiceName(),
                m.getOperationName(),
                total,
                confidence,
                ExecutionTimeAnalyzer.roundToTwoDecimals(cpScore),
                ExecutionTimeAnalyzer.roundToTwoDecimals(latScore),
                ExecutionTimeAnalyzer.roundToTwoDecimals(errScore),
                ExecutionTimeAnalyzer.roundToTwoDecimals(corrScore),
                ExecutionTimeAnalyzer.roundToTwoDecimals(recScore),
                ExecutionTimeAnalyzer.roundToTwoDecimals(avgCpPct),
                m.getLeafErrorSpanCount(),
                m.getPropagatedErrorSpanCount(),
                m.getTraceIds().size()
        );
    }
}
