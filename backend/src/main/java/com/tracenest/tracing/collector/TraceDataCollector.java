package com.tracenest.tracing.collector;

import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import com.tracenest.repository.SpanRepository;
import com.tracenest.repository.TraceRepository;
import com.tracenest.tracing.mapper.TraceTelemetryMapper;
import com.tracenest.tracing.model.SpanModel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * TraceDataCollector – Ingestion pipeline persisting distributed trace and span data.
 */
@Service
@RequiredArgsConstructor
public class TraceDataCollector {

    private final TraceRepository traceRepository;
    private final SpanRepository spanRepository;
    private final TraceTelemetryMapper mapper;

    /**
     * Ingest and persist a single span and its trace context.
     * Uses REQUIRES_NEW propagation to ensure telemetry persistence succeeds
     * independently of the business transaction boundary.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void collectSpan(SpanModel model) {
        if (model == null || model.traceId() == null || model.spanId() == null) {
            return;
        }

        // Safely ignore duplicate spans identified by (traceId, spanId)
        if (spanRepository.existsByTraceIdAndSpanId(model.traceId(), model.spanId())) {
            return;
        }

        TraceEntity traceEntity = traceRepository.findByTraceId(model.traceId())
                .orElseGet(() -> traceRepository.save(mapper.toNewTraceEntity(model)));

        boolean traceModified = false;
        boolean isRootSpan = model.parentSpanId() == null || model.parentSpanId().isBlank();

        if (isRootSpan) {
            if (model.serviceName() != null && !model.serviceName().isBlank()) {
                traceEntity.setServiceName(TraceTelemetryMapper.truncate(model.serviceName(), 100));
                traceModified = true;
            }
            if (model.startTime() != null) {
                traceEntity.setTimestamp(model.startTime());
                traceModified = true;
            }
            if (model.environment() != null && !model.environment().isBlank()) {
                traceEntity.setEnvironment(TraceTelemetryMapper.truncate(model.environment(), 100));
                traceModified = true;
            }
            if (model.httpEndpoint() != null) {
                traceEntity.setEndpoint(TraceTelemetryMapper.truncate(model.httpEndpoint(), 255));
                traceModified = true;
            }
            if (model.httpMethod() != null) {
                traceEntity.setHttpMethod(TraceTelemetryMapper.truncate(model.httpMethod(), 10));
                traceModified = true;
            }
            if (model.httpStatusCode() != null) {
                traceEntity.setStatusCode(model.httpStatusCode());
                traceModified = true;
            } else if ("ERROR".equalsIgnoreCase(model.status()) && traceEntity.getStatusCode() < 400) {
                traceEntity.setStatusCode(500);
                traceModified = true;
            }
        } else {
            if ((traceEntity.getEnvironment() == null || traceEntity.getEnvironment().isBlank())
                    && model.environment() != null && !model.environment().isBlank()) {
                traceEntity.setEnvironment(TraceTelemetryMapper.truncate(model.environment(), 100));
                traceModified = true;
            }
            if ("ERROR".equalsIgnoreCase(model.status()) && traceEntity.getStatusCode() < 400) {
                traceEntity.setStatusCode(model.httpStatusCode() != null && model.httpStatusCode() >= 400
                        ? model.httpStatusCode()
                        : 500);
                traceModified = true;
            }
        }

        if (model.durationMs() > traceEntity.getDurationMs()) {
            traceEntity.setDurationMs(model.durationMs());
            traceModified = true;
        }
        if (model.demo() && !traceEntity.isDemo()) {
            traceEntity.setDemo(true);
            traceModified = true;
        }

        if (traceModified) {
            traceEntity = traceRepository.save(traceEntity);
        }

        SpanEntity spanEntity = mapper.toSpanEntity(model, traceEntity);
        spanRepository.save(spanEntity);
    }
}
