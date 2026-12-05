package com.tracenest.rca.model;

import com.tracenest.entity.AnomalyEntity;

import java.util.*;

/**
 * CorrelationResult – Groups an investigation's target anomaly with temporally,
 * trace-linked, and dependency-connected anomalies into a unified incident scope.
 */
public record CorrelationResult(
        AnomalyEntity primaryAnomaly,
        List<AnomalyEntity> correlatedAnomalies,
        List<String> candidateTraceIds,
        List<String> affectedServices,
        Map<String, Set<String>> serviceDependencies,
        String incidentKey,
        UUID existingIncidentId
) {
    public CorrelationResult {
        correlatedAnomalies = correlatedAnomalies != null ? Collections.unmodifiableList(correlatedAnomalies) : List.of();
        candidateTraceIds = candidateTraceIds != null ? Collections.unmodifiableList(candidateTraceIds) : List.of();
        affectedServices = affectedServices != null ? Collections.unmodifiableList(affectedServices) : List.of();
        serviceDependencies = serviceDependencies != null ? Collections.unmodifiableMap(serviceDependencies) : Map.of();
    }
}
