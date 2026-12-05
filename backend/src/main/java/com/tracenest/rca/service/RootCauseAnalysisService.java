package com.tracenest.rca.service;

import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.entity.IncidentEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.rca.analyzer.TraceEvidenceCollector;
import com.tracenest.rca.correlation.AnomalyCorrelationEngine;
import com.tracenest.rca.dto.RootCauseAnalysisResponse;
import com.tracenest.rca.engine.RootCauseScoringEngine;
import com.tracenest.rca.model.*;
import com.tracenest.repository.AnomalyRepository;
import com.tracenest.repository.IncidentRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * RootCauseAnalysisService – Coordinates anomaly correlation, telemetry investigation,
 * evidence scoring, deduplicated incident persistence, and human-readable RCA explanations.
 */
@Service
@RequiredArgsConstructor
public class RootCauseAnalysisService {

    private final AnomalyRepository anomalyRepository;
    private final IncidentRepository incidentRepository;
    private final AnomalyCorrelationEngine correlationEngine;
    private final TraceEvidenceCollector evidenceCollector;
    private final RootCauseScoringEngine scoringEngine;

    /**
     * Trigger or refresh Root Cause Analysis for the specified anomaly and persist/update
     * the grouped incident without duplicating existing incident records.
     *
     * @param anomalyId target anomaly UUID
     * @return evidence-based root cause analysis response
     */
    @Transactional
    public RootCauseAnalysisResponse analyzeAnomaly(UUID anomalyId) {
        AnomalyEntity primaryAnomaly = anomalyRepository.findById(anomalyId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Anomaly with ID '%s' not found".formatted(anomalyId)
                ));

        CorrelationResult correlation = correlationEngine.correlate(primaryAnomaly);
        TraceEvidenceBundle bundle = evidenceCollector.collectEvidence(correlation);
        List<ScoredRootCauseCandidate> ranked = scoringEngine.scoreAndRank(bundle);

        ScoredRootCauseCandidate topCandidate = ranked.isEmpty() ? null : ranked.get(0);
        boolean conclusive = scoringEngine.isConclusive(topCandidate, bundle);

        IncidentEntity incident = resolveOrCreateIncident(correlation);
        populateIncidentFindings(incident, correlation, bundle, ranked, topCandidate, conclusive);

        IncidentEntity savedIncident = incidentRepository.saveAndFlush(incident);

        // Link all correlated anomalies to this single grouped incident to prevent duplicates
        for (AnomalyEntity correlatedAnomaly : correlation.correlatedAnomalies()) {
            if (!savedIncident.getId().equals(correlatedAnomaly.getIncidentId())) {
                correlatedAnomaly.setIncidentId(savedIncident.getId());
                anomalyRepository.save(correlatedAnomaly);
            }
        }

        return RootCauseAnalysisResponse.fromEntity(savedIncident);
    }

    /**
     * Retrieve a previously completed RCA result for a specific anomaly.
     */
    @Transactional(readOnly = true)
    public RootCauseAnalysisResponse getRcaForAnomaly(UUID anomalyId) {
        AnomalyEntity anomaly = anomalyRepository.findById(anomalyId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Anomaly with ID '%s' not found".formatted(anomalyId)
                ));

        UUID incidentId = anomaly.getIncidentId();
        if (incidentId == null) {
            throw new ResourceNotFoundException(
                    "Root cause analysis has not been run yet for anomaly '%s'".formatted(anomalyId)
            );
        }

        IncidentEntity incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Incident '%s' linked to anomaly '%s' was not found".formatted(incidentId, anomalyId)
                ));

        return RootCauseAnalysisResponse.fromEntity(incident);
    }

    /**
     * Retrieve paginated RCA incidents with optional status and severity filters.
     */
    @Transactional(readOnly = true)
    public Page<RootCauseAnalysisResponse> getIncidents(
            IncidentStatus status,
            AnomalySeverity severity,
            Pageable pageable
    ) {
        Specification<IncidentEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (severity != null) {
                predicates.add(cb.equal(root.get("severity"), severity));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return incidentRepository.findAll(spec, pageable).map(RootCauseAnalysisResponse::fromEntity);
    }

    /**
     * Retrieve detailed incident findings by incident ID.
     */
    @Transactional(readOnly = true)
    public RootCauseAnalysisResponse getIncidentById(UUID incidentId) {
        IncidentEntity incident = incidentRepository.findById(incidentId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Incident with ID '%s' not found".formatted(incidentId)
                ));
        return RootCauseAnalysisResponse.fromEntity(incident);
    }

    private IncidentEntity resolveOrCreateIncident(CorrelationResult correlation) {
        if (correlation.existingIncidentId() != null) {
            Optional<IncidentEntity> byId = incidentRepository.findById(correlation.existingIncidentId());
            if (byId.isPresent()) {
                return byId.get();
            }
        }
        return incidentRepository.findByIncidentKey(correlation.incidentKey())
                .orElseGet(() -> IncidentEntity.builder()
                        .incidentKey(correlation.incidentKey())
                        .primaryAnomalyId(correlation.primaryAnomaly().getId())
                        .createdAt(Instant.now())
                        .build());
    }

    private void populateIncidentFindings(
            IncidentEntity incident,
            CorrelationResult correlation,
            TraceEvidenceBundle bundle,
            List<ScoredRootCauseCandidate> ranked,
            ScoredRootCauseCandidate top,
            boolean conclusive
    ) {
        List<String> anomalyIdStrings = correlation.correlatedAnomalies().stream()
                .map(a -> a.getId().toString())
                .distinct()
                .toList();

        AnomalySeverity maxSeverity = correlation.correlatedAnomalies().stream()
                .map(AnomalyEntity::getSeverity)
                .max(Comparator.comparingInt(Enum::ordinal))
                .orElse(correlation.primaryAnomaly().getSeverity());

        List<String> evidenceList = buildEvidenceList(correlation, bundle, ranked);
        List<String> contributingFactors = buildContributingFactors(correlation, bundle, ranked);
        List<String> recommendations = buildRecommendations(conclusive, top, correlation, bundle);
        String problemSummary = buildProblemSummary(correlation);

        String suspectedRootCause;
        String affectedOperation;
        double confidenceScore;
        String rationale;
        IncidentStatus status;

        if (conclusive && top != null) {
            status = IncidentStatus.OPEN;
            confidenceScore = top.confidenceScore();
            affectedOperation = top.operationName();
            suspectedRootCause = top.operationName() != null
                    ? "Most likely contributing factor: operation '%s' in service '%s' (evidence-based hypothesis)"
                            .formatted(top.operationName(), top.serviceName())
                    : "Most likely contributing factor: service '%s' (evidence-based hypothesis)"
                            .formatted(top.serviceName());
            rationale = String.format(
                    "Ranked #1 out of %d candidate(s) with total evidence score %.2f/100 (confidence %.2f): "
                            + "CriticalPath=%.2f/30, LatencyDeviation=%.2f/20, ErrorEvidence=%.2f/25, "
                            + "Correlation=%.2f/15, Recurrence=%.2f/10 across %d examined trace(s).",
                    ranked.size(), top.totalScore(), top.confidenceScore(),
                    top.criticalPathScore(), top.latencyDeviationScore(), top.errorScore(),
                    top.correlationScore(), top.recurrenceScore(), bundle.examinedTraceIds().size()
            );
        } else {
            status = IncidentStatus.INCONCLUSIVE;
            confidenceScore = top != null ? Math.min(top.confidenceScore(), 0.34) : 0.0;
            affectedOperation = null;
            suspectedRootCause = "Inconclusive: insufficient corroborating trace or span evidence to isolate a specific root cause";
            rationale = bundle.examinedTraceIds().isEmpty()
                    ? "No persisted traces were available to corroborate the anomaly; correlation alone does not prove causation."
                    : String.format(
                            "Examined %d trace(s), but the highest candidate score (%.2f/100) remained below the %.0f-point conclusive threshold.",
                            bundle.examinedTraceIds().size(),
                            top != null ? top.totalScore() : 0.0,
                            35.0
                    );
        }

        incident.setStatus(status);
        incident.setConclusive(conclusive);
        incident.setRelatedAnomalyIds(new ArrayList<>(anomalyIdStrings));
        incident.setAffectedServices(new ArrayList<>(correlation.affectedServices()));
        incident.setSuspectedRootCause(truncate(suspectedRootCause, 500));
        incident.setAffectedOperation(affectedOperation != null ? truncate(affectedOperation, 255) : null);
        incident.setSeverity(maxSeverity);
        incident.setConfidenceScore(confidenceScore);
        incident.setEvidence(evidenceList);
        incident.setContributingFactors(contributingFactors);
        incident.setRecommendedInvestigation(recommendations);
        incident.setExaminedTraceIds(new ArrayList<>(bundle.examinedTraceIds()));
        incident.setProblemSummary(truncate(problemSummary, 1000));
        incident.setRootCauseRationale(truncate(rationale, 1500));
        incident.setAnalysisTimestamp(Instant.now());
    }

    private String buildProblemSummary(CorrelationResult correlation) {
        AnomalyEntity primary = correlation.primaryAnomaly();
        return String.format(
                "Detected %s anomaly (%s severity) on service '%s'%s: %s [correlated anomalies: %d, affected services: %s]",
                primary.getAnomalyType(),
                primary.getSeverity(),
                primary.getServiceName(),
                primary.getOperationName() != null ? " operation '" + primary.getOperationName() + "'" : "",
                primary.getExplanation(),
                correlation.correlatedAnomalies().size(),
                String.join(", ", correlation.affectedServices())
        );
    }

    private List<String> buildEvidenceList(
            CorrelationResult correlation,
            TraceEvidenceBundle bundle,
            List<ScoredRootCauseCandidate> ranked
    ) {
        List<String> evidence = new ArrayList<>();
        for (AnomalyEntity anomaly : correlation.correlatedAnomalies()) {
            evidence.add("Anomaly [%s] %s on '%s': observed=%.2f %s vs baseline=%.2f %s (score=%.2f)"
                    .formatted(
                            anomaly.getSeverity(), anomaly.getAnomalyType(), anomaly.getServiceName(),
                            anomaly.getObservedValue(), anomaly.getMetricUnit(),
                            anomaly.getExpectedBaseline(), anomaly.getMetricUnit(),
                            anomaly.getDeviationScore() != null ? anomaly.getDeviationScore() : 0.0
                    ));
        }
        evidence.add("Inspected %d trace(s); %d trace(s) failed with HTTP >= 400"
                .formatted(bundle.examinedTraceIds().size(), bundle.failedTraceCount()));

        for (ScoredRootCauseCandidate candidate : ranked.stream().limit(3).toList()) {
            evidence.add("Candidate '%s%s': avgCriticalPath=%.1f%%, leafErrors=%d, propagatedErrors=%d, score=%.2f/100"
                    .formatted(
                            candidate.serviceName(),
                            candidate.operationName() != null ? "/" + candidate.operationName() : "",
                            candidate.avgCriticalPathSharePct(),
                            candidate.leafErrorCount(),
                            candidate.propagatedErrorCount(),
                            candidate.totalScore()
                    ));
        }

        bundle.diagnosticWarnings().stream().limit(5)
                .forEach(w -> evidence.add("Telemetry diagnostic: " + w));
        return evidence;
    }

    private List<String> buildContributingFactors(
            CorrelationResult correlation,
            TraceEvidenceBundle bundle,
            List<ScoredRootCauseCandidate> ranked
    ) {
        List<String> factors = new ArrayList<>();
        bundle.serviceDependencies().forEach((caller, callees) ->
                factors.add("Observed dependency edge: %s -> [%s]".formatted(caller, String.join(", ", callees)))
        );

        for (ScoredRootCauseCandidate candidate : ranked) {
            if (candidate.leafErrorCount() > 0) {
                factors.add("Leaf failure inside '%s/%s' (%d error span(s) without failing child dependencies)"
                        .formatted(candidate.serviceName(), candidate.operationName(), candidate.leafErrorCount()));
            } else if (candidate.propagatedErrorCount() > 0) {
                factors.add("Upstream error propagation on '%s/%s' (%d span(s) impacted by failing downstream calls)"
                        .formatted(candidate.serviceName(), candidate.operationName(), candidate.propagatedErrorCount()));
            }
            if (candidate.avgCriticalPathSharePct() >= 25.0) {
                factors.add("High critical-path latency share (%.1f%%) attributed to '%s%s'"
                        .formatted(
                                candidate.avgCriticalPathSharePct(),
                                candidate.serviceName(),
                                candidate.operationName() != null ? "/" + candidate.operationName() : ""
                        ));
            }
        }

        if (factors.isEmpty() && !correlation.affectedServices().isEmpty()) {
            factors.add("Temporal co-occurrence across service(s): " + String.join(", ", correlation.affectedServices()));
        }
        return factors;
    }

    private List<String> buildRecommendations(
            boolean conclusive,
            ScoredRootCauseCandidate top,
            CorrelationResult correlation,
            TraceEvidenceBundle bundle
    ) {
        List<String> recommendations = new ArrayList<>();
        if (!conclusive || top == null) {
            recommendations.add("Verify OpenTelemetry sampling is enabled and trace context propagation headers (traceparent) are preserved across all affected services.");
            recommendations.add("Inspect application logs and infrastructure metrics (CPU, memory, DB pool) around " + correlation.primaryAnomaly().getDetectedAt() + " for service '" + correlation.primaryAnomaly().getServiceName() + "'.");
            recommendations.add("Collect additional request traces before re-running POST /api/v1/rca/analyze/{anomalyId}.");
            return recommendations;
        }

        String opLabel = top.operationName() != null ? top.operationName() : "service operations";
        if (top.leafErrorCount() > 0 || bundle.failedTraceCount() > 0) {
            recommendations.add("Inspect error logs, exception stack traces, and downstream dependency health for '%s' (%s)."
                    .formatted(top.serviceName(), opLabel));
        }
        if (top.avgCriticalPathSharePct() >= 25.0 || top.latencyDeviationScore() > 0) {
            recommendations.add("Profile slow execution inside '%s' (%s), checking database query plans, lock contention, and downstream timeouts."
                    .formatted(top.serviceName(), opLabel));
        }
        if (!bundle.serviceDependencies().isEmpty()) {
            recommendations.add("Review timeout, retry, and circuit-breaker configurations along dependent service call chains.");
        }
        recommendations.add("Compare recent deployments or configuration changes on '%s' prior to %s."
                .formatted(top.serviceName(), correlation.primaryAnomaly().getDetectedAt()));
        return recommendations;
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
