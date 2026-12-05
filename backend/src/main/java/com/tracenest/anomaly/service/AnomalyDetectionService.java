package com.tracenest.anomaly.service;

import com.tracenest.anomaly.detector.AnomalyDetectionContext;
import com.tracenest.anomaly.detector.AnomalyDetectionContext.ServiceOperationKey;
import com.tracenest.anomaly.detector.AnomalyDetector;
import com.tracenest.anomaly.dto.AnomalyResponse;
import com.tracenest.anomaly.dto.DetectionRunResponse;
import com.tracenest.anomaly.model.AnomalyDetectionProperties;
import com.tracenest.anomaly.model.DetectedAnomalyCandidate;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * AnomalyDetectionService – Coordinates time-windowed telemetry retrieval, baseline construction,
 * multi-detector execution, deduplication, and persistence of detected anomalies.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnomalyDetectionService {

    private static final int MAX_PERSISTED_TRACE_IDS = 20;

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final AnomalyRepository anomalyRepository;
    private final List<AnomalyDetector> detectors;
    private final AnomalyDetectionProperties properties;

    private final AtomicBoolean detectionInProgress = new AtomicBoolean(false);
    private final AtomicReference<Instant> lastProcessedAt = new AtomicReference<>();

    /**
     * Execute an anomaly detection pass anchored at {@code Instant.now()}.
     */
    @Transactional
    public DetectionRunResponse runDetection() {
        return runDetection(Instant.now());
    }

    /**
     * Execute an anomaly detection pass over the configured historical baseline and
     * evaluation window ending at {@code referenceTime}.
     *
     * @param referenceTime upper inclusive timestamp bound for evaluation
     * @return structured summary of the detection pass
     */
    @Transactional
    public DetectionRunResponse runDetection(Instant referenceTime) {
        if (!detectionInProgress.compareAndSet(false, true)) {
            log.debug("Skipping anomaly detection pass because another execution is already running");
            return new DetectionRunResponse(referenceTime, 0, 0, 0, 0, true, List.of());
        }

        try {
            Instant effectiveRef = referenceTime != null ? referenceTime : Instant.now();
            AnomalyDetectionProperties.Baseline baseCfg = properties.getBaseline();

            Duration evalDuration = Duration.ofMinutes(Math.max(1, baseCfg.getEvaluationWindowMinutes()));
            Duration baselineDuration = Duration.ofMinutes(Math.max(1, baseCfg.getWindowMinutes()));

            Instant evaluationStart = effectiveRef.minus(evalDuration);
            Instant baselineStart = evaluationStart.minus(baselineDuration);

            // Load only telemetry inside [baselineStart, effectiveRef] using indexed timestamp queries
            List<TraceEntity> traces = traceRepository.findByTimestampBetweenOrderByTimestampAsc(baselineStart, effectiveRef);
            List<SpanEntity> spans = spanRepository.findByStartTimeBetweenOrderByStartTimeAsc(baselineStart, effectiveRef);

            if (traces.isEmpty() && spans.isEmpty()) {
                lastProcessedAt.set(effectiveRef);
                return new DetectionRunResponse(effectiveRef, 0, 0, 0, 0, false, List.of());
            }

            AnomalyDetectionContext context = buildContext(
                    baselineStart, evaluationStart, effectiveRef, traces, spans
            );

            List<DetectedAnomalyCandidate> candidates = new ArrayList<>();
            for (AnomalyDetector detector : detectors) {
                try {
                    candidates.addAll(detector.detect(context));
                } catch (Exception ex) {
                    log.warn("Detector {} failed during cycle: {}", detector.getClass().getSimpleName(), ex.getMessage());
                }
            }

            int createdCount = 0;
            int updatedCount = 0;
            List<AnomalyResponse> persistedAlerts = new ArrayList<>();

            for (DetectedAnomalyCandidate candidate : candidates) {
                Optional<AnomalyEntity> existingOpt = anomalyRepository.findByDeduplicationKey(candidate.deduplicationKey());
                if (existingOpt.isPresent()) {
                    AnomalyEntity updated = mergeExistingAnomaly(existingOpt.get(), candidate, effectiveRef);
                    persistedAlerts.add(AnomalyResponse.fromEntity(anomalyRepository.save(updated)));
                    updatedCount++;
                } else {
                    AnomalyEntity created = buildNewEntity(candidate, effectiveRef);
                    persistedAlerts.add(AnomalyResponse.fromEntity(anomalyRepository.save(created)));
                    createdCount++;
                }
            }

            lastProcessedAt.set(effectiveRef);
            return new DetectionRunResponse(
                    effectiveRef,
                    traces.size(),
                    spans.size(),
                    createdCount,
                    updatedCount,
                    false,
                    persistedAlerts
            );
        } finally {
            detectionInProgress.set(false);
        }
    }

    /**
     * Check whether new trace or span telemetry has arrived since the previous detection pass.
     */
    public boolean hasNewTelemetrySinceLastRun() {
        Instant watermark = lastProcessedAt.get();
        if (watermark == null) {
            return true;
        }
        return traceRepository.existsByTimestampAfter(watermark)
                || spanRepository.existsByStartTimeAfter(watermark);
    }

    public Instant getLastProcessedAt() {
        return lastProcessedAt.get();
    }

    public boolean isDetectionInProgress() {
        return detectionInProgress.get();
    }

    private AnomalyDetectionContext buildContext(
            Instant baselineStart,
            Instant evaluationStart,
            Instant referenceTime,
            List<TraceEntity> traces,
            List<SpanEntity> spans
    ) {
        Map<String, List<TraceEntity>> baselineTracesByService = new LinkedHashMap<>();
        Map<String, List<TraceEntity>> evaluationTracesByService = new LinkedHashMap<>();

        for (TraceEntity trace : traces) {
            if (trace.getServiceName() == null || trace.getTimestamp() == null) {
                continue;
            }
            if (trace.getTimestamp().isBefore(evaluationStart)) {
                baselineTracesByService.computeIfAbsent(trace.getServiceName(), k -> new ArrayList<>()).add(trace);
            } else {
                evaluationTracesByService.computeIfAbsent(trace.getServiceName(), k -> new ArrayList<>()).add(trace);
            }
        }

        Map<ServiceOperationKey, List<SpanEntity>> baselineSpansByOp = new LinkedHashMap<>();
        Map<ServiceOperationKey, List<SpanEntity>> evaluationSpansByOp = new LinkedHashMap<>();

        for (SpanEntity span : spans) {
            if (span.getServiceName() == null || span.getOperationName() == null || span.getStartTime() == null) {
                continue;
            }
            ServiceOperationKey key = new ServiceOperationKey(span.getServiceName(), span.getOperationName());
            if (span.getStartTime().isBefore(evaluationStart)) {
                baselineSpansByOp.computeIfAbsent(key, k -> new ArrayList<>()).add(span);
            } else {
                evaluationSpansByOp.computeIfAbsent(key, k -> new ArrayList<>()).add(span);
            }
        }

        return new AnomalyDetectionContext(
                baselineStart,
                evaluationStart,
                referenceTime,
                baselineTracesByService,
                evaluationTracesByService,
                baselineSpansByOp,
                evaluationSpansByOp
        );
    }

    private AnomalyEntity buildNewEntity(DetectedAnomalyCandidate candidate, Instant detectedAt) {
        return AnomalyEntity.builder()
                .serviceName(candidate.serviceName())
                .operationName(candidate.operationName())
                .anomalyType(candidate.anomalyType())
                .severity(candidate.severity())
                .observedValue(candidate.observedValue())
                .expectedBaseline(candidate.expectedBaseline())
                .baselineStdDev(candidate.baselineStdDev())
                .deviationScore(candidate.deviationScore())
                .metricUnit(candidate.metricUnit())
                .detectedAt(detectedAt)
                .lastSeenAt(detectedAt)
                .occurrenceCount(1)
                .deduplicationKey(candidate.deduplicationKey())
                .explanation(truncateExplanation(candidate.explanation()))
                .relatedTraceIds(new ArrayList<>(candidate.relatedTraceIds()))
                .build();
    }

    private AnomalyEntity mergeExistingAnomaly(
            AnomalyEntity existing,
            DetectedAnomalyCandidate candidate,
            Instant seenAt
    ) {
        existing.setLastSeenAt(seenAt);
        existing.setOccurrenceCount((existing.getOccurrenceCount() != null ? existing.getOccurrenceCount() : 1) + 1);

        if (candidate.severity().ordinal() > existing.getSeverity().ordinal()) {
            existing.setSeverity(candidate.severity());
        }

        // Preserve highest spike or most extreme deviation for same active alert
        boolean moreSevereObservation = switch (candidate.anomalyType()) {
            case TRAFFIC_DROP -> candidate.observedValue() < existing.getObservedValue();
            default -> candidate.observedValue() > existing.getObservedValue();
        };
        if (moreSevereObservation) {
            existing.setObservedValue(candidate.observedValue());
            existing.setExpectedBaseline(candidate.expectedBaseline());
            existing.setBaselineStdDev(candidate.baselineStdDev());
            existing.setDeviationScore(candidate.deviationScore());
            existing.setExplanation(truncateExplanation(candidate.explanation()));
        }

        Set<String> mergedTraceIds = new LinkedHashSet<>(
                existing.getRelatedTraceIds() != null ? existing.getRelatedTraceIds() : List.of()
        );
        mergedTraceIds.addAll(candidate.relatedTraceIds());
        List<String> boundedTraceIds = mergedTraceIds.stream()
                .limit(MAX_PERSISTED_TRACE_IDS)
                .collect(Collectors.toCollection(ArrayList::new));
        existing.setRelatedTraceIds(boundedTraceIds);

        return existing;
    }

    private String truncateExplanation(String explanation) {
        if (explanation == null || explanation.isBlank()) {
            return "Operational anomaly detected";
        }
        return explanation.length() <= 1000 ? explanation : explanation.substring(0, 1000);
    }
}
