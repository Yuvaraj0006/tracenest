package com.tracenest.anomaly;

import com.tracenest.analysis.analyzer.ErrorAnalyzer;
import com.tracenest.anomaly.algorithm.StatisticalBaselineCalculator;
import com.tracenest.anomaly.detector.*;
import com.tracenest.anomaly.detector.AnomalyDetectionContext.ServiceOperationKey;
import com.tracenest.anomaly.model.*;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyDetectionEngineUnitTest {

    private StatisticalBaselineCalculator calculator;
    private AnomalyDetectionProperties properties;
    private LatencyAnomalyDetector latencyDetector;
    private ErrorRateAnomalyDetector errorRateDetector;
    private TrafficAnomalyDetector trafficDetector;
    private SpanDurationAnomalyDetector spanDurationDetector;

    private Instant referenceTime;
    private Instant evaluationStart;
    private Instant baselineStart;

    @BeforeEach
    void setUp() {
        calculator = new StatisticalBaselineCalculator();
        properties = new AnomalyDetectionProperties();
        latencyDetector = new LatencyAnomalyDetector(calculator, properties);
        errorRateDetector = new ErrorRateAnomalyDetector(calculator, new ErrorAnalyzer(), properties);
        trafficDetector = new TrafficAnomalyDetector(calculator, properties);
        spanDurationDetector = new SpanDurationAnomalyDetector(calculator, properties);

        referenceTime = Instant.parse("2026-12-01T16:00:00Z");
        evaluationStart = referenceTime.minusSeconds(5 * 60L);
        baselineStart = evaluationStart.minusSeconds(60 * 60L);
    }

    @Test
    @DisplayName("Normal response-time pattern produces zero latency anomalies")
    void normalResponseTimeNoAnomaly() {
        List<TraceEntity> baseline = List.of(
                trace("t-1", "order-service", 200, 95L, baselineStart.plusSeconds(60)),
                trace("t-2", "order-service", 200, 102L, baselineStart.plusSeconds(120)),
                trace("t-3", "order-service", 200, 98L, baselineStart.plusSeconds(180)),
                trace("t-4", "order-service", 200, 105L, baselineStart.plusSeconds(240)),
                trace("t-5", "order-service", 200, 100L, baselineStart.plusSeconds(300))
        );
        List<TraceEntity> evaluation = List.of(
                trace("t-6", "order-service", 200, 104L, evaluationStart.plusSeconds(60)),
                trace("t-7", "order-service", 200, 97L, evaluationStart.plusSeconds(120))
        );

        AnomalyDetectionContext ctx = traceContext(
                Map.of("order-service", baseline),
                Map.of("order-service", evaluation)
        );

        assertThat(latencyDetector.detect(ctx)).isEmpty();
    }

    @Test
    @DisplayName("Sudden latency increase triggers Z-score LATENCY_SPIKE with accurate severity tiers")
    void suddenLatencySpikeAndSeverityClassification() {
        List<TraceEntity> baseline = List.of(
                trace("b-1", "payment-service", 200, 90L, baselineStart.plusSeconds(60)),
                trace("b-2", "payment-service", 200, 100L, baselineStart.plusSeconds(120)),
                trace("b-3", "payment-service", 200, 110L, baselineStart.plusSeconds(180)),
                trace("b-4", "payment-service", 200, 95L, baselineStart.plusSeconds(240)),
                trace("b-5", "payment-service", 200, 105L, baselineStart.plusSeconds(300))
        );
        // Mean = 100ms, StdDev = 7.91ms -> 450ms gives Z ~= 44.2 (CRITICAL)
        List<TraceEntity> evaluation = List.of(
                trace("spike-1", "payment-service", 200, 450L, evaluationStart.plusSeconds(30))
        );

        AnomalyDetectionContext ctx = traceContext(
                Map.of("payment-service", baseline),
                Map.of("payment-service", evaluation)
        );

        List<DetectedAnomalyCandidate> results = latencyDetector.detect(ctx);
        assertThat(results).hasSize(1);
        DetectedAnomalyCandidate spike = results.get(0);
        assertThat(spike.anomalyType()).isEqualTo(AnomalyType.LATENCY_SPIKE);
        assertThat(spike.severity()).isEqualTo(AnomalySeverity.CRITICAL);
        assertThat(spike.observedValue()).isEqualTo(450.0);
        assertThat(spike.expectedBaseline()).isEqualTo(100.0);
        assertThat(spike.deviationScore()).isGreaterThan(5.0);
        assertThat(spike.relatedTraceIds()).containsExactly("spike-1");

        // Verify all 4 severity thresholds directly
        assertThat(calculator.classifyByZScore(2.2)).isEqualTo(AnomalySeverity.LOW);
        assertThat(calculator.classifyByZScore(3.0)).isEqualTo(AnomalySeverity.MEDIUM);
        assertThat(calculator.classifyByZScore(4.2)).isEqualTo(AnomalySeverity.HIGH);
        assertThat(calculator.classifyByZScore(5.5)).isEqualTo(AnomalySeverity.CRITICAL);
    }

    @Test
    @DisplayName("High error rate compared to healthy baseline detects HIGH_ERROR_RATE")
    void highErrorRateDetection() {
        List<TraceEntity> baseline = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            baseline.add(trace("ok-" + i, "checkout-service", 200, 80L, baselineStart.plusSeconds(i * 60L)));
        }
        // Evaluation: 3 out of 4 failed (75% error rate vs 0% baseline -> CRITICAL)
        List<TraceEntity> evaluation = List.of(
                trace("e-1", "checkout-service", 500, 120L, evaluationStart.plusSeconds(10)),
                trace("e-2", "checkout-service", 502, 130L, evaluationStart.plusSeconds(20)),
                trace("e-3", "checkout-service", 503, 140L, evaluationStart.plusSeconds(30)),
                trace("ok-eval", "checkout-service", 200, 75L, evaluationStart.plusSeconds(40))
        );

        AnomalyDetectionContext ctx = traceContext(
                Map.of("checkout-service", baseline),
                Map.of("checkout-service", evaluation)
        );

        List<DetectedAnomalyCandidate> results = errorRateDetector.detect(ctx);
        assertThat(results).hasSize(1);
        DetectedAnomalyCandidate alert = results.get(0);
        assertThat(alert.anomalyType()).isEqualTo(AnomalyType.HIGH_ERROR_RATE);
        assertThat(alert.severity()).isEqualTo(AnomalySeverity.CRITICAL);
        assertThat(alert.observedValue()).isEqualTo(75.0);
        assertThat(alert.expectedBaseline()).isEqualTo(0.0);
        assertThat(alert.relatedTraceIds()).containsExactlyInAnyOrder("e-1", "e-2", "e-3");
    }

    @Test
    @DisplayName("Traffic spike and traffic drop detectors accurately evaluate time-bucketed volumes")
    void trafficSpikeAndDropDetection() {
        // 4 historical 5-minute buckets before evaluationStart with ~10 req/bucket (9, 10, 11, 10)
        List<TraceEntity> baselineSpikeSvc = buildBucketedTraces("catalog-service", new int[]{9, 10, 11, 10});
        List<TraceEntity> evalSpike = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            evalSpike.add(trace("spk-" + i, "catalog-service", 200, 50L, evaluationStart.plusSeconds(i * 5L)));
        }

        // 4 historical 5-minute buckets with ~20 req/bucket (19, 20, 21, 20) -> drop to 1 req
        List<TraceEntity> baselineDropSvc = buildBucketedTraces("auth-service", new int[]{19, 20, 21, 20});
        List<TraceEntity> evalDrop = List.of(
                trace("drop-1", "auth-service", 200, 40L, evaluationStart.plusSeconds(30))
        );

        AnomalyDetectionContext ctx = traceContext(
                Map.of("catalog-service", baselineSpikeSvc, "auth-service", baselineDropSvc),
                Map.of("catalog-service", evalSpike, "auth-service", evalDrop)
        );

        List<DetectedAnomalyCandidate> trafficAnomalies = trafficDetector.detect(ctx);
        assertThat(trafficAnomalies).hasSize(2);

        DetectedAnomalyCandidate spike = trafficAnomalies.stream()
                .filter(a -> a.serviceName().equals("catalog-service"))
                .findFirst().orElseThrow();
        assertThat(spike.anomalyType()).isEqualTo(AnomalyType.TRAFFIC_SPIKE);
        assertThat(spike.observedValue()).isEqualTo(40.0);
        assertThat(spike.expectedBaseline()).isEqualTo(10.0);

        DetectedAnomalyCandidate drop = trafficAnomalies.stream()
                .filter(a -> a.serviceName().equals("auth-service"))
                .findFirst().orElseThrow();
        assertThat(drop.anomalyType()).isEqualTo(AnomalyType.TRAFFIC_DROP);
        assertThat(drop.observedValue()).isEqualTo(1.0);
        assertThat(drop.expectedBaseline()).isEqualTo(20.0);
    }

    @Test
    @DisplayName("Span duration anomaly isolates operations cleanly without mixing unrelated operations")
    void spanDurationAnomalyByServiceAndOperation() {
        ServiceOperationKey fastHealthOp = new ServiceOperationKey("inventory-service", "healthCheck");
        ServiceOperationKey dbOp = new ServiceOperationKey("inventory-service", "SELECT stock");

        List<SpanEntity> dbBaseline = List.of(
                span("s1", "t1", "inventory-service", "SELECT stock", 15L, baselineStart.plusSeconds(60)),
                span("s2", "t2", "inventory-service", "SELECT stock", 18L, baselineStart.plusSeconds(120)),
                span("s3", "t3", "inventory-service", "SELECT stock", 20L, baselineStart.plusSeconds(180)),
                span("s4", "t4", "inventory-service", "SELECT stock", 17L, baselineStart.plusSeconds(240)),
                span("s5", "t5", "inventory-service", "SELECT stock", 20L, baselineStart.plusSeconds(300))
        );
        // Only 2 samples for healthCheck (<5) -> must NOT mix with SELECT stock or fire anomaly!
        List<SpanEntity> healthBaseline = List.of(
                span("h1", "t1", "inventory-service", "healthCheck", 2L, baselineStart.plusSeconds(60)),
                span("h2", "t2", "inventory-service", "healthCheck", 2L, baselineStart.plusSeconds(120))
        );

        SpanEntity dbSpike = span("s-spike", "trace-slow-db", "inventory-service", "SELECT stock", 350L, evaluationStart.plusSeconds(20));
        SpanEntity healthSpike = span("h-eval", "trace-health", "inventory-service", "healthCheck", 500L, evaluationStart.plusSeconds(25));

        AnomalyDetectionContext ctx = new AnomalyDetectionContext(
                baselineStart, evaluationStart, referenceTime,
                Collections.emptyMap(), Collections.emptyMap(),
                Map.of(dbOp, dbBaseline, fastHealthOp, healthBaseline),
                Map.of(dbOp, List.of(dbSpike), fastHealthOp, List.of(healthSpike))
        );

        List<DetectedAnomalyCandidate> results = spanDurationDetector.detect(ctx);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).anomalyType()).isEqualTo(AnomalyType.SPAN_DURATION_ANOMALY);
        assertThat(results.get(0).operationName()).isEqualTo("SELECT stock");
        assertThat(results.get(0).relatedTraceIds()).containsExactly("trace-slow-db");
    }

    @Test
    @DisplayName("Insufficient baseline data or null observations never produce false anomalies")
    void insufficientBaselineAndNullValuesNeverTriggerFalsePositives() {
        // Only 3 observations (< minObservations=5) plus nulls that must not be treated as zero
        List<TraceEntity> insufficientTraces = Arrays.asList(
                trace("i-1", "new-service", 200, 20L, baselineStart.plusSeconds(60)),
                trace("i-2", "new-service", 200, 25L, baselineStart.plusSeconds(120)),
                trace("i-3", "new-service", 200, null, baselineStart.plusSeconds(180))
        );
        List<TraceEntity> evalExtreme = List.of(
                trace("big-1", "new-service", 500, 9000L, evaluationStart.plusSeconds(30))
        );

        AnomalyDetectionContext ctx = traceContext(
                Map.of("new-service", insufficientTraces),
                Map.of("new-service", evalExtreme)
        );

        assertThat(latencyDetector.detect(ctx)).isEmpty();
        assertThat(errorRateDetector.detect(ctx)).isEmpty();
        assertThat(trafficDetector.detect(ctx)).isEmpty();

        BaselineStats nullStats = calculator.calculateNumericBaseline(
                "new-service", null, Arrays.asList(10.0, null, Double.NaN, 20.0), 0.0, 3
        );
        assertThat(nullStats.sufficient()).isFalse();
        assertThat(nullStats.sampleCount()).isEqualTo(2);
    }

    private List<TraceEntity> buildBucketedTraces(String serviceName, int[] perBucketCounts) {
        List<TraceEntity> list = new ArrayList<>();
        int numBuckets = perBucketCounts.length;
        long bucketSec = 5 * 60L;
        Instant start = evaluationStart.minusSeconds(numBuckets * bucketSec);
        int seq = 0;
        for (int b = 0; b < numBuckets; b++) {
            Instant bucketStart = start.plusSeconds(b * bucketSec);
            for (int c = 0; c < perBucketCounts[b]; c++) {
                list.add(trace(serviceName + "-b" + b + "-" + (seq++), serviceName, 200, 40L, bucketStart.plusSeconds(5L + c)));
            }
        }
        return list;
    }

    private AnomalyDetectionContext traceContext(
            Map<String, List<TraceEntity>> baselineTraces,
            Map<String, List<TraceEntity>> evalTraces
    ) {
        return new AnomalyDetectionContext(
                baselineStart, evaluationStart, referenceTime,
                baselineTraces, evalTraces,
                Collections.emptyMap(), Collections.emptyMap()
        );
    }

    private TraceEntity trace(String traceId, String serviceName, int statusCode, Long durationMs, Instant ts) {
        return TraceEntity.builder()
                .id(UUID.randomUUID())
                .traceId(traceId)
                .serviceName(serviceName)
                .endpoint("/v1/test")
                .httpMethod("GET")
                .statusCode(statusCode)
                .durationMs(durationMs)
                .timestamp(ts)
                .build();
    }

    private SpanEntity span(String spanId, String traceId, String serviceName, String op, long durationMs, Instant start) {
        return SpanEntity.builder()
                .id(UUID.randomUUID())
                .spanId(spanId)
                .traceId(traceId)
                .serviceName(serviceName)
                .operationName(op)
                .startTime(start)
                .endTime(start.plusMillis(durationMs))
                .durationMs(durationMs)
                .status("OK")
                .build();
    }
}
