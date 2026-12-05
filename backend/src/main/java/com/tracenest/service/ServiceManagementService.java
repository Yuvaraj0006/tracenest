package com.tracenest.service;

import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.dto.ServiceResponse;
import com.tracenest.dto.ServiceUpdateRequest;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.exception.DuplicateResourceException;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.security.HealthCheckUrlValidator;
import com.tracenest.health.service.ServiceHealthSnapshotStore;
import com.tracenest.repository.ServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * ServiceManagementService – Core business logic for managing registered microservices.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ServiceManagementService {

    /**
     * Built-in demo service names allowed to carry {@code demo=true} even when an explicit
     * {@code environment="demo"} field is omitted.
     */
    public static final Set<String> BUILTIN_DEMO_SERVICE_NAMES = Set.of(
            "order-service",
            "payment-service",
            "inventory-service"
    );

    private final ServiceRepository serviceRepository;
    private final HealthCheckUrlValidator healthCheckUrlValidator;
    private final ServiceHealthSnapshotStore healthSnapshotStore;

    /**
     * Registers a new microservice in TraceNest.
     * Newly registered services always start with {@link ServiceHealthStatus#UNKNOWN}
     * until verified by an active health check.
     *
     * @param request the registration details
     * @return the created service representation
     * @throws DuplicateResourceException if a service with the same name already exists
     */
    @Transactional
    public ServiceResponse registerService(ServiceCreateRequest request) {
        String normalizedName = request.serviceName().trim();

        if (serviceRepository.existsByServiceName(normalizedName)) {
            throw new DuplicateResourceException(
                    "Service with name '%s' is already registered".formatted(normalizedName)
            );
        }

        boolean effectiveDemo = validateAndResolveDemoFlag(
                request.demo(),
                false,
                normalizedName,
                request.environment()
        );

        String normalizedServiceUrl = normalizeAndValidateUrl(request.serviceUrl());
        String normalizedHealthUrl = normalizeAndValidateUrl(request.healthCheckUrl());

        ServiceEntity entity = ServiceEntity.builder()
                .serviceName(normalizedName)
                .serviceDescription(request.serviceDescription() != null ? request.serviceDescription().trim() : null)
                .serviceStatus(request.getEffectiveStatus())
                .serviceUrl(normalizedServiceUrl)
                .healthCheckUrl(normalizedHealthUrl)
                .healthStatus(ServiceHealthStatus.UNKNOWN)
                .demo(effectiveDemo)
                .build();

        ServiceEntity saved = serviceRepository.save(entity);
        return ServiceResponse.fromEntity(saved);
    }

    /**
     * Retrieves all registered microservices.
     *
     * @return list of service responses
     */
    public List<ServiceResponse> getAllServices() {
        return serviceRepository.findAll().stream()
                .map(ServiceResponse::fromEntity)
                .toList();
    }

    /**
     * Retrieves a single registered microservice by its unique ID.
     *
     * @param id the service UUID
     * @return the service representation
     * @throws ResourceNotFoundException if no service with the ID exists
     */
    public ServiceResponse getServiceById(UUID id) {
        return serviceRepository.findById(id)
                .map(ServiceResponse::fromEntity)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Service with ID '%s' not found".formatted(id)
                ));
    }

    /**
     * Updates an existing registered microservice.
     *
     * @param id the service UUID to update
     * @param request the updated service details
     * @return the updated service representation
     * @throws ResourceNotFoundException if no service with the ID exists
     * @throws DuplicateResourceException if the updated name is already taken by another service
     */
    @Transactional
    public ServiceResponse updateService(UUID id, ServiceUpdateRequest request) {
        ServiceEntity entity = serviceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Service with ID '%s' not found".formatted(id)
                ));

        String newNormalizedName = request.serviceName().trim();
        boolean effectiveDemo = validateAndResolveDemoFlag(
                request.demo(),
                entity.isDemo(),
                newNormalizedName,
                request.environment()
        );

        if (!entity.getServiceName().equalsIgnoreCase(newNormalizedName)) {
            if (serviceRepository.existsByServiceName(newNormalizedName)) {
                throw new DuplicateResourceException(
                        "Service with name '%s' is already registered by another service".formatted(newNormalizedName)
                );
            }
            entity.setServiceName(newNormalizedName);
        }

        String previousTarget = entity.resolveTargetHealthUrl();
        String normalizedServiceUrl = normalizeAndValidateUrl(request.serviceUrl());
        String normalizedHealthUrl = normalizeAndValidateUrl(request.healthCheckUrl());

        entity.setServiceDescription(request.serviceDescription() != null ? request.serviceDescription().trim() : null);
        entity.setServiceStatus(request.serviceStatus().toUpperCase().trim());
        entity.setServiceUrl(normalizedServiceUrl);
        entity.setHealthCheckUrl(normalizedHealthUrl);
        entity.setDemo(effectiveDemo);

        String newTarget = entity.resolveTargetHealthUrl();
        if (!Objects.equals(previousTarget, newTarget)) {
            entity.setHealthStatus(ServiceHealthStatus.UNKNOWN);
            entity.setLastHealthError(null);
            entity.setHealthResponseTimeMs(null);
            entity.setLastHealthCheckAt(null);
            healthSnapshotStore.evict(id);
        }

        ServiceEntity updated = serviceRepository.save(entity);
        return ServiceResponse.fromEntity(updated);
    }

    /**
     * Deletes a registered microservice by its ID.
     *
     * @param id the service UUID to delete
     * @throws ResourceNotFoundException if no service with the ID exists
     */
    @Transactional
    public void deleteService(UUID id) {
        if (!serviceRepository.existsById(id)) {
            throw new ResourceNotFoundException(
                    "Service with ID '%s' not found".formatted(id)
            );
        }
        serviceRepository.deleteById(id);
        healthSnapshotStore.evict(id);
    }

    /**
     * Prevents non-demo production services from being marked {@code demo=true} to suppress alerts.
     */
    private boolean validateAndResolveDemoFlag(
            Boolean requestedDemo,
            boolean existingDemo,
            String serviceName,
            String environment
    ) {
        boolean eligible = isDemoEligibleService(serviceName, environment);

        if (Boolean.TRUE.equals(requestedDemo)) {
            if (!eligible) {
                throw new IllegalArgumentException(
                        "Service '%s' cannot be marked demo=true unless environment is 'demo' or serviceName is one of %s"
                                .formatted(serviceName, BUILTIN_DEMO_SERVICE_NAMES)
                );
            }
            return true;
        }

        if (Boolean.FALSE.equals(requestedDemo)) {
            return false;
        }

        // Preserve demo=true on update only if the resulting service name/environment still qualifies as demo.
        return existingDemo && eligible;
    }

    private boolean isDemoEligibleService(String serviceName, String environment) {
        if (environment != null && "demo".equalsIgnoreCase(environment.trim())) {
            return true;
        }
        return serviceName != null && BUILTIN_DEMO_SERVICE_NAMES.contains(serviceName.trim().toLowerCase(Locale.ROOT));
    }

    private String normalizeAndValidateUrl(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        String trimmed = candidate.trim();
        healthCheckUrlValidator.validate(trimmed);
        return trimmed;
    }
}
