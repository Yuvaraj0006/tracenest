package com.tracenest.rca.correlation;

import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.rca.model.CorrelationResult;
import com.tracenest.rca.model.RcaProperties;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * AnomalyCorrelationEngine – Groups temporally proximate, trace-linked, and
 * dependency-connected anomalies into a single coherent incident scope.
 */
@Component
@RequiredArgsConstructor
public class AnomalyCorrelationEngine {

    private final AnomalyRepository anomalyRepository;
    private final SpanRepository spanRepository;
    private final TraceRepository traceRepository;
    private final RcaProperties properties;

    /**
     * Correlate related anomalies, distributed trace IDs, and service dependencies around a target anomaly.
     */
    public CorrelationResult correlate(AnomalyEntity primaryAnomaly) {
        Instant anchor = primaryAnomaly.getDetectedAt() != null
                ? primaryAnomaly.getDetectedAt()
                : Instant.now();

        Duration window = Duration.ofMinutes(Math.max(1, properties.getCorrelationWindowMinutes()));
        List<AnomalyEntity> windowCandidates = anomalyRepository.findByDetectedAtBetweenOrderByDetectedAtAsc(
                anchor.minus(window),
                anchor.plus(window)
        );

        Set<String> primaryTraces = new LinkedHashSet<>(safeList(primaryAnomaly.getRelatedTraceIds()));
        Map<String, Set<String>> serviceDependencies = new LinkedHashMap<>();
        Set<String> traceConnectedServices = new LinkedHashSet<>();
        traceConnectedServices.add(primaryAnomaly.getServiceName());

        // Discover upstream/downstream service dependencies from spans on primary anomaly's traces
        for (String traceId : primaryTraces) {
            List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(traceId);
            extractServiceGraph(spans, traceConnectedServices, serviceDependencies);
        }

        List<AnomalyEntity> correlated = new ArrayList<>();
        Set<UUID> seenIds = new LinkedHashSet<>();
        correlated.add(primaryAnomaly);
        seenIds.add(primaryAnomaly.getId());

        for (AnomalyEntity candidate : windowCandidates) {
            if (candidate.getId() == null || seenIds.contains(candidate.getId())) {
                continue;
            }
            if (isCorrelated(primaryAnomaly, candidate, primaryTraces, traceConnectedServices)) {
                correlated.add(candidate);
                seenIds.add(candidate.getId());
                for (String extraTraceId : safeList(candidate.getRelatedTraceIds())) {
                    if (!primaryTraces.contains(extraTraceId)) {
                        List<SpanEntity> spans = spanRepository.findByTraceIdOrderByStartTimeAsc(extraTraceId);
                        extractServiceGraph(spans, traceConnectedServices, serviceDependencies);
                    }
                }
            }
        }

        // Collect unique candidate trace IDs across correlated anomalies (bounded)
        Set<String> traceIdSet = new LinkedHashSet<>();
        for (AnomalyEntity anomaly : correlated) {
            for (String traceId : safeList(anomaly.getRelatedTraceIds())) {
                traceIdSet.add(traceId);
                if (traceIdSet.size() >= properties.getMaxTracesToInvestigate()) {
                    break;
                }
            }
        }

        // If correlated anomalies had no trace references attached, look up recent traces for the affected service(s)
        if (traceIdSet.isEmpty()) {
            List<TraceEntity> fallbackTraces = traceRepository.findByTimestampBetweenOrderByTimestampAsc(
                    anchor.minus(window),
                    anchor.plusSeconds(60)
            );
            Set<String> targetServices = new HashSet<>();
            for (AnomalyEntity a : correlated) {
                targetServices.add(a.getServiceName());
            }
            for (TraceEntity trace : fallbackTraces) {
                if (targetServices.contains(trace.getServiceName()) && trace.getTraceId() != null) {
                    traceIdSet.add(trace.getTraceId());
                    if (traceIdSet.size() >= properties.getMaxTracesToInvestigate()) {
                        break;
                    }
                }
            }
        }

        Set<String> affectedServices = new LinkedHashSet<>(traceConnectedServices);
        for (AnomalyEntity anomaly : correlated) {
            if (anomaly.getServiceName() != null) {
                affectedServices.add(anomaly.getServiceName());
            }
        }

        // Reuse an existing incident ID if any anomaly in the correlated cluster already belongs to one
        UUID existingIncidentId = primaryAnomaly.getIncidentId();
        if (existingIncidentId == null) {
            for (AnomalyEntity anomaly : correlated) {
                if (anomaly.getIncidentId() != null) {
                    existingIncidentId = anomaly.getIncidentId();
                    break;
                }
            }
        }

        String incidentKey = buildIncidentKey(anchor, affectedServices, traceIdSet);

        return new CorrelationResult(
                primaryAnomaly,
                correlated,
                new ArrayList<>(traceIdSet),
                new ArrayList<>(affectedServices),
                serviceDependencies,
                incidentKey,
                existingIncidentId
        );
    }

    private boolean isCorrelated(
            AnomalyEntity primary,
            AnomalyEntity candidate,
            Set<String> primaryTraces,
            Set<String> traceConnectedServices
    ) {
        if (primary.getIncidentId() != null && primary.getIncidentId().equals(candidate.getIncidentId())) {
            return true;
        }
        if (primary.getServiceName().equalsIgnoreCase(candidate.getServiceName())) {
            return true;
        }
        if (traceConnectedServices.contains(candidate.getServiceName())) {
            return true;
        }
        for (String otherTrace : safeList(candidate.getRelatedTraceIds())) {
            if (primaryTraces.contains(otherTrace)) {
                return true;
            }
        }
        return false;
    }

    private void extractServiceGraph(
            List<SpanEntity> spans,
            Set<String> connectedServices,
            Map<String, Set<String>> serviceDependencies
    ) {
        if (spans == null || spans.isEmpty()) {
            return;
        }
        Map<String, SpanEntity> bySpanId = new HashMap<>();
        for (SpanEntity span : spans) {
            if (span.getSpanId() != null) {
                bySpanId.put(span.getSpanId(), span);
            }
            if (span.getServiceName() != null) {
                connectedServices.add(span.getServiceName());
            }
        }
        for (SpanEntity span : spans) {
            if (span.getParentSpanId() != null) {
                SpanEntity parent = bySpanId.get(span.getParentSpanId());
                if (parent != null && parent.getServiceName() != null && span.getServiceName() != null
                        && !parent.getServiceName().equals(span.getServiceName())) {
                    serviceDependencies
                            .computeIfAbsent(parent.getServiceName(), k -> new LinkedHashSet<>())
                            .add(span.getServiceName());
                }
            }
        }
    }

    private String buildIncidentKey(Instant anchor, Set<String> affectedServices, Set<String> traceIds) {
        long bucketSeconds = Math.max(60L, properties.getIncidentBucketMinutes() * 60L);
        long bucketIndex = anchor.getEpochSecond() / bucketSeconds;

        List<String> sortedServices = affectedServices.stream().sorted().toList();
        String scope = sortedServices.isEmpty() ? "unknown" : String.join("+", sortedServices);
        if (!traceIds.isEmpty()) {
            String firstSortedTrace = traceIds.stream().sorted().findFirst().orElse("");
            scope = scope + "#" + Integer.toHexString(firstSortedTrace.hashCode());
        }
        String raw = "INC:%s:%d".formatted(scope, bucketIndex);
        return raw.length() <= 255 ? raw : raw.substring(0, 255);
    }

    private List<String> safeList(List<String> list) {
        return list == null ? Collections.emptyList() : list;
    }
}
