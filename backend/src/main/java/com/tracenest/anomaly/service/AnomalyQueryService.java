package com.tracenest.anomaly.service;

import com.tracenest.anomaly.dto.AnomalyResponse;
import com.tracenest.anomaly.dto.AnomalySummaryResponse;
import com.tracenest.anomaly.model.AnomalySeverity;
import com.tracenest.anomaly.model.AnomalyType;
import com.tracenest.entity.AnomalyEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.AnomalyRepository;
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
 * AnomalyQueryService – Read-only query and aggregation API for persisted anomaly alerts.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnomalyQueryService {

    private final AnomalyRepository anomalyRepository;

    /**
     * Retrieve paginated anomalies optionally filtered by service name, severity, and anomaly type.
     */
    public Page<AnomalyResponse> getAnomalies(
            String serviceName,
            AnomalySeverity severity,
            AnomalyType anomalyType,
            Pageable pageable
    ) {
        Specification<AnomalyEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (serviceName != null && !serviceName.isBlank()) {
                predicates.add(cb.equal(cb.lower(root.get("serviceName")), serviceName.trim().toLowerCase()));
            }
            if (severity != null) {
                predicates.add(cb.equal(root.get("severity"), severity));
            }
            if (anomalyType != null) {
                predicates.add(cb.equal(root.get("anomalyType"), anomalyType));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return anomalyRepository.findAll(spec, pageable).map(AnomalyResponse::fromEntity);
    }

    /**
     * Retrieve a single anomaly alert by its UUID identifier.
     */
    public AnomalyResponse getAnomalyById(UUID id) {
        AnomalyEntity entity = anomalyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Anomaly with ID '%s' not found".formatted(id)
                ));
        return AnomalyResponse.fromEntity(entity);
    }

    /**
     * Retrieve paginated anomalies scoped to a specific microservice.
     */
    public Page<AnomalyResponse> getAnomaliesForService(
            String serviceName,
            AnomalySeverity severity,
            AnomalyType anomalyType,
            Pageable pageable
    ) {
        if (serviceName == null || serviceName.isBlank()) {
            throw new IllegalArgumentException("Service name must not be blank");
        }
        return getAnomalies(serviceName.trim(), severity, anomalyType, pageable);
    }

    /**
     * Compute system-wide anomaly counts grouped by severity, type, and service.
     */
    public AnomalySummaryResponse getSummary() {
        long total = anomalyRepository.count();

        Map<AnomalySeverity, Long> bySeverity = new EnumMap<>(AnomalySeverity.class);
        for (AnomalySeverity s : AnomalySeverity.values()) {
            bySeverity.put(s, 0L);
        }
        for (Object[] row : anomalyRepository.countGroupedBySeverity()) {
            AnomalySeverity s = (AnomalySeverity) row[0];
            Long count = (Long) row[1];
            if (s != null && count != null) {
                bySeverity.put(s, count);
            }
        }

        Map<AnomalyType, Long> byType = new EnumMap<>(AnomalyType.class);
        for (AnomalyType t : AnomalyType.values()) {
            byType.put(t, 0L);
        }
        for (Object[] row : anomalyRepository.countGroupedByType()) {
            AnomalyType t = (AnomalyType) row[0];
            Long count = (Long) row[1];
            if (t != null && count != null) {
                byType.put(t, count);
            }
        }

        Map<String, Long> byService = new LinkedHashMap<>();
        for (Object[] row : anomalyRepository.countGroupedByServiceName()) {
            String svc = (String) row[0];
            Long count = (Long) row[1];
            if (svc != null && count != null) {
                byService.put(svc, count);
            }
        }

        Instant latestDetectedAt = anomalyRepository.findLatestDetectedAt();

        return new AnomalySummaryResponse(total, bySeverity, byType, byService, latestDetectedAt);
    }
}
