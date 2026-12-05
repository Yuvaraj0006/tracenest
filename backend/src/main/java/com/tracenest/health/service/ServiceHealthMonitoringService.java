package com.tracenest.health.service;

import com.tracenest.entity.HealthCheckRecordEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.health.client.ServiceHealthProbeClient;
import com.tracenest.health.dto.HealthCheckRecordResponse;
import com.tracenest.health.dto.ServiceHealthResponse;
import com.tracenest.health.dto.ServiceHealthSummaryResponse;
import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.model.HealthProbeResult;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.HealthCheckRecordRepository;
import com.tracenest.repository.ServiceRepository;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ServiceHealthMonitoringService – Orchestrates bounded concurrent health probing,
 * manual and periodic checks, status aggregation, and selective persistence.
 */
@Slf4j
@Service
public class ServiceHealthMonitoringService {

    private static final int MAX_HISTORY_LIMIT = 200;
    private static final int MAX_ERROR_LENGTH = 500;

    private final ServiceRepository serviceRepository;
    private final HealthCheckRecordRepository historyRepository;
    private final ServiceHealthProbeClient probeClient;
    private final ServiceHealthSnapshotStore snapshotStore;
    private final HealthMonitoringProperties properties;
    private final ExecutorService probeExecutor;
    private final AtomicBoolean batchRunning = new AtomicBoolean(false);

    public ServiceHealthMonitoringService(
            ServiceRepository serviceRepository,
            ServiceHealthProbeClient probeClient,
            ServiceHealthSnapshotStore snapshotStore,
            HealthMonitoringProperties properties
    ) {
        this(serviceRepository, null, probeClient, snapshotStore, properties);
    }

    @Autowired
    public ServiceHealthMonitoringService(
            ServiceRepository serviceRepository,
            HealthCheckRecordRepository historyRepository,
            ServiceHealthProbeClient probeClient,
            ServiceHealthSnapshotStore snapshotStore,
            HealthMonitoringProperties properties
    ) {
        this.serviceRepository = serviceRepository;
        this.historyRepository = historyRepository;
        this.probeClient = probeClient;
        this.snapshotStore = snapshotStore;
        this.properties = properties;
        int concurrency = Math.max(1, properties.getHttp().getMaxConcurrency());
        this.probeExecutor = Executors.newFixedThreadPool(concurrency);
    }

    @PreDestroy
    public void shutdownExecutor() {
        probeExecutor.shutdown();
        try {
            if (!probeExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                probeExecutor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            probeExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns current health status for every registered microservice,
     * never assuming UP solely from registry presence.
     */
    public List<ServiceHealthResponse> getAllServiceHealth() {
        List<ServiceEntity> entities = serviceRepository.findAll();
        snapshotStore.retainOnly(entities.stream().map(ServiceEntity::getId).toList());
        return entities.stream()
                .sorted(Comparator.comparing(ServiceEntity::getServiceName, String.CASE_INSENSITIVE_ORDER))
                .map(entity -> ServiceHealthResponse.from(entity, snapshotStore.get(entity.getId())))
                .toList();
    }

    /**
     * Returns current health status for a single registered microservice.
     */
    public ServiceHealthResponse getServiceHealth(UUID serviceId) {
        ServiceEntity entity = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Service with ID '%s' not found".formatted(serviceId)
                ));
        return ServiceHealthResponse.from(entity, snapshotStore.get(entity.getId()));
    }

    /**
     * Aggregates counts across UP, DOWN, DEGRADED, and UNKNOWN services.
     */
    public ServiceHealthSummaryResponse getHealthSummary() {
        List<ServiceHealthResponse> services = getAllServiceHealth();
        Map<ServiceHealthStatus, Long> counts = new EnumMap<>(ServiceHealthStatus.class);
        for (ServiceHealthStatus status : ServiceHealthStatus.values()) {
            counts.put(status, 0L);
        }
        for (ServiceHealthResponse svc : services) {
            ServiceHealthStatus effective = svc.healthStatus() != null
                    ? svc.healthStatus()
                    : ServiceHealthStatus.UNKNOWN;
            counts.merge(effective, 1L, Long::sum);
        }

        return new ServiceHealthSummaryResponse(
                services.size(),
                counts.get(ServiceHealthStatus.UP),
                counts.get(ServiceHealthStatus.DOWN),
                counts.get(ServiceHealthStatus.DEGRADED),
                counts.get(ServiceHealthStatus.UNKNOWN),
                Instant.now()
        );
    }

    /**
     * Executes an immediate manual health check for one registered service and persists the result.
     */
    public ServiceHealthResponse checkServiceHealth(UUID serviceId) {
        ServiceEntity entity = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Service with ID '%s' not found".formatted(serviceId)
                ));
        HealthProbeResult result = executeProbeSafely(entity);
        ServiceEntity persisted = applyProbeOutcome(entity, result, true);
        return ServiceHealthResponse.from(persisted, result);
    }

    /**
     * Checks all registered services concurrently using a bounded executor pool.
     * Each service runs independently so one unreachable or slow endpoint never blocks others.
     *
     * @param manual true when triggered via user REST request; false for background scheduler ticks
     */
    public List<ServiceHealthResponse> checkAllServices(boolean manual) {
        List<ServiceEntity> services = serviceRepository.findAll();
        if (services.isEmpty()) {
            return List.of();
        }
        if (!batchRunning.compareAndSet(false, true)) {
            log.debug("Health check sweep skipped because another sweep is currently running");
            return getAllServiceHealth();
        }

        try {
            List<CompletableFuture<ProbeOutcome>> futures = services.stream()
                    .map(entity -> CompletableFuture
                            .supplyAsync(() -> new ProbeOutcome(entity, executeProbeSafely(entity)), probeExecutor)
                            .exceptionally(ex -> {
                                log.warn("Health check task failed unexpectedly for '{}': {}",
                                        entity.getServiceName(), ex.getMessage());
                                return new ProbeOutcome(
                                        entity,
                                        new HealthProbeResult(
                                                ServiceHealthStatus.DOWN,
                                                null,
                                                Instant.now(),
                                                "Health probe execution error"
                                        )
                                );
                            }))
                    .toList();

            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();

            List<ProbeOutcome> outcomes = futures.stream()
                    .map(CompletableFuture::join)
                    .toList();

            for (ProbeOutcome outcome : outcomes) {
                applyProbeOutcome(outcome.entity(), outcome.result(), manual);
            }

            return getAllServiceHealth();
        } finally {
            batchRunning.set(false);
        }
    }

    private HealthProbeResult executeProbeSafely(ServiceEntity entity) {
        String targetUrl = entity.resolveTargetHealthUrl();
        if (targetUrl == null) {
            return new HealthProbeResult(
                    ServiceHealthStatus.UNKNOWN,
                    null,
                    Instant.now(),
                    "No health-check URL configured"
            );
        }
        return probeClient.probe(targetUrl);
    }

    private ServiceEntity applyProbeOutcome(
            ServiceEntity entity,
            HealthProbeResult result,
            boolean forcePersist
    ) {
        snapshotStore.put(entity.getId(), result);
        persistHistoryRecord(entity, result);

        ServiceHealthStatus previousStatus = entity.getHealthStatus() != null
                ? entity.getHealthStatus()
                : ServiceHealthStatus.UNKNOWN;
        String previousError = entity.getLastHealthError();

        boolean statusChanged = previousStatus != result.status();
        boolean neverCheckedInDb = entity.getLastHealthCheckAt() == null;
        boolean errorChanged = !Objects.equals(previousError, result.errorMessage());

        if (!forcePersist && !statusChanged && !neverCheckedInDb && !errorChanged) {
            // Skip redundant database updates when health status and error state are unchanged
            return entity;
        }

        entity.setHealthStatus(result.status());
        entity.setLastHealthCheckAt(result.checkedAt());
        entity.setHealthResponseTimeMs(result.responseTimeMs());
        if (result.status() == ServiceHealthStatus.UP) {
            entity.setLastSuccessfulCheckAt(result.checkedAt());
            entity.setLastHealthError(null);
        } else {
            entity.setLastHealthError(result.errorMessage());
        }

        ServiceEntity saved = serviceRepository.save(entity);
        if (statusChanged) {
            log.info(
                    "Service '{}' health transitioned {} -> {} (latency={} ms)",
                    saved.getServiceName(),
                    previousStatus,
                    saved.getHealthStatus(),
                    result.responseTimeMs()
            );
        }
        return saved;
    }

    /**
     * Retrieve persisted probe history for a service ordered newest first.
     */
    @Transactional(readOnly = true)
    public List<HealthCheckRecordResponse> getServiceHealthHistory(
            UUID serviceId,
            int limit,
            Instant from,
            Instant to
    ) {
        if (!serviceRepository.existsById(serviceId)) {
            throw new ResourceNotFoundException("Service with ID '%s' not found".formatted(serviceId));
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("'from' timestamp must not be after 'to' timestamp");
        }
        if (historyRepository == null) {
            return List.of();
        }

        int boundedLimit = Math.min(Math.max(1, limit), MAX_HISTORY_LIMIT);
        PageRequest pageable = PageRequest.of(0, boundedLimit, Sort.by(Sort.Direction.DESC, "checkedAt"));

        Specification<HealthCheckRecordEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("service").get("id"), serviceId));
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("checkedAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("checkedAt"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return historyRepository.findAll(spec, pageable).getContent().stream()
                .map(HealthCheckRecordResponse::from)
                .toList();
    }

    /**
     * Removes health-check history records older than configured retention days.
     */
    @Transactional
    public long purgeExpiredHistory() {
        if (historyRepository == null) {
            return 0L;
        }
        int retentionDays = Math.max(1, properties.getHistory().getRetentionDays());
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        return historyRepository.deleteExpiredBefore(cutoff);
    }

    private void persistHistoryRecord(ServiceEntity entity, HealthProbeResult result) {
        if (historyRepository == null || entity.getId() == null) {
            return;
        }
        String sanitizedError = result.status() == ServiceHealthStatus.UP
                ? null
                : sanitizeError(result.errorMessage());

        HealthCheckRecordEntity record = HealthCheckRecordEntity.builder()
                .service(entity)
                .status(result.status() != null ? result.status() : ServiceHealthStatus.UNKNOWN)
                .httpStatusCode(result.httpStatusCode())
                .responseTimeMs(result.responseTimeMs())
                .errorMessage(sanitizedError)
                .checkedAt(result.checkedAt() != null ? result.checkedAt() : Instant.now())
                .build();
        historyRepository.save(record);
    }

    private static String sanitizeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String singleLine = raw.replace('\r', ' ').replace('\n', ' ').trim();
        return singleLine.length() <= MAX_ERROR_LENGTH
                ? singleLine
                : singleLine.substring(0, MAX_ERROR_LENGTH - 3) + "...";
    }

    private record ProbeOutcome(ServiceEntity entity, HealthProbeResult result) {
    }
}
