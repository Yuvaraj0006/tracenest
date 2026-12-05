package com.tracenest.tracing.collector;

import com.tracenest.entity.TraceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import com.tracenest.tracing.model.SpanResponse;
import com.tracenest.tracing.model.TraceDetailResponse;
import com.tracenest.tracing.model.TraceFilterCriteria;
import com.tracenest.tracing.model.TraceSummaryResponse;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TraceRetrievalService – Provides query capabilities for traces and associated spans.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TraceRetrievalService {

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;

    /**
     * Retrieve all traces with pagination.
     */
    public Page<TraceSummaryResponse> getTraces(Pageable pageable) {
        return traceRepository.findAll(pageable)
                .map(TraceSummaryResponse::fromEntity);
    }

    /**
     * Retrieve traces filtered server-side by service, traceId, status, environment, and time range.
     */
    public Page<TraceSummaryResponse> getTraces(TraceFilterCriteria filter, Pageable pageable) {
        if (filter == null || filter.isEmpty()) {
            return getTraces(pageable);
        }
        Specification<TraceEntity> spec = buildSpecification(filter);
        return traceRepository.findAll(spec, pageable)
                .map(TraceSummaryResponse::fromEntity);
    }

    private Specification<TraceEntity> buildSpecification(TraceFilterCriteria filter) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (hasText(filter.service()) && !"ALL".equalsIgnoreCase(filter.service().trim())) {
                predicates.add(cb.equal(
                        cb.lower(root.get("serviceName")),
                        filter.service().trim().toLowerCase(Locale.ROOT)
                ));
            }

            if (hasText(filter.traceId())) {
                String pattern = "%" + filter.traceId().trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("traceId")), pattern));
            }

            if (hasText(filter.environment()) && !"ALL".equalsIgnoreCase(filter.environment().trim())) {
                predicates.add(cb.equal(
                        cb.lower(root.get("environment")),
                        filter.environment().trim().toLowerCase(Locale.ROOT)
                ));
            }

            if (filter.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("timestamp"), filter.from()));
            }
            if (filter.to() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("timestamp"), filter.to()));
            }

            if (hasText(filter.status()) && !"ALL".equalsIgnoreCase(filter.status().trim())) {
                String statusToken = filter.status().trim().toUpperCase(Locale.ROOT);
                switch (statusToken) {
                    case "SUCCESS", "HEALTHY", "OK" ->
                            predicates.add(cb.lessThan(root.get("statusCode"), 400));
                    case "2XX" -> {
                        predicates.add(cb.greaterThanOrEqualTo(root.get("statusCode"), 200));
                        predicates.add(cb.lessThan(root.get("statusCode"), 300));
                    }
                    case "ERROR", "FAILED" ->
                            predicates.add(cb.greaterThanOrEqualTo(root.get("statusCode"), 400));
                    case "4XX" -> {
                        predicates.add(cb.greaterThanOrEqualTo(root.get("statusCode"), 400));
                        predicates.add(cb.lessThan(root.get("statusCode"), 500));
                    }
                    case "5XX" ->
                            predicates.add(cb.greaterThanOrEqualTo(root.get("statusCode"), 500));
                    default -> {
                        try {
                            int exactCode = Integer.parseInt(statusToken);
                            predicates.add(cb.equal(root.get("statusCode"), exactCode));
                        } catch (NumberFormatException ex) {
                            throw new IllegalArgumentException(
                                    "Invalid trace status filter '%s'. Allowed: SUCCESS, ERROR, 2XX, 4XX, 5XX, or HTTP code."
                                            .formatted(filter.status())
                            );
                        }
                    }
                }
            }

            if (hasText(filter.query())) {
                String pattern = "%" + filter.query().trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("traceId")), pattern),
                        cb.like(cb.lower(root.get("serviceName")), pattern),
                        cb.like(cb.lower(root.get("endpoint")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Retrieve a full trace by its distributed trace ID, including all child spans.
     */
    public TraceDetailResponse getTraceByTraceId(String traceId) {
        TraceEntity trace = findTraceOrThrow(traceId);
        return TraceDetailResponse.of(trace, loadOrderedSpans(traceId));
    }

    /**
     * Retrieve the ordered list of spans belonging to a trace ID.
     *
     * @throws ResourceNotFoundException when no trace exists for the given ID
     */
    public List<SpanResponse> getSpansByTraceId(String traceId) {
        findTraceOrThrow(traceId);
        return loadOrderedSpans(traceId);
    }

    private TraceEntity findTraceOrThrow(String traceId) {
        return traceRepository.findByTraceId(traceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Trace with ID '%s' not found".formatted(traceId)
                ));
    }

    private List<SpanResponse> loadOrderedSpans(String traceId) {
        return spanRepository.findByTraceIdOrderByStartTimeAsc(traceId).stream()
                .map(SpanResponse::fromEntity)
                .toList();
    }
}
