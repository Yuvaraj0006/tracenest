package com.tracenest.service;

import com.tracenest.dto.ServiceCreateRequest;
import com.tracenest.dto.ServiceResponse;
import com.tracenest.dto.ServiceUpdateRequest;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.exception.DuplicateResourceException;
import com.tracenest.exception.ResourceNotFoundException;
import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.security.HealthCheckUrlValidator;
import com.tracenest.health.service.ServiceHealthSnapshotStore;
import com.tracenest.repository.ServiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * ServiceManagementServiceTest – Unit tests verifying core business logic.
 */
@ExtendWith(MockitoExtension.class)
class ServiceManagementServiceTest {

    @Mock
    private ServiceRepository serviceRepository;

    @Spy
    private HealthCheckUrlValidator healthCheckUrlValidator = createTestUrlValidator();

    @Spy
    private ServiceHealthSnapshotStore healthSnapshotStore = new ServiceHealthSnapshotStore();

    @InjectMocks
    private ServiceManagementService serviceManagementService;

    private static HealthCheckUrlValidator createTestUrlValidator() {
        HealthMonitoringProperties props = new HealthMonitoringProperties();
        props.getSecurity().setAllowLocalhost(true);
        return new HealthCheckUrlValidator(props);
    }

    private UUID sampleId;
    private ServiceEntity sampleEntity;

    @BeforeEach
    void setUp() {
        sampleId = UUID.randomUUID();
        sampleEntity = ServiceEntity.builder()
                .id(sampleId)
                .serviceName("order-service")
                .serviceDescription("Handles customer orders")
                .serviceStatus("ACTIVE")
                .createdAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("registerService successfully creates a new service")
    void registerServiceSuccess() {
        ServiceCreateRequest request = new ServiceCreateRequest(
                "order-service",
                "Handles customer orders",
                "ACTIVE"
        );

        when(serviceRepository.existsByServiceName("order-service")).thenReturn(false);
        when(serviceRepository.save(any(ServiceEntity.class))).thenReturn(sampleEntity);

        ServiceResponse response = serviceManagementService.registerService(request);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(sampleId);
        assertThat(response.serviceName()).isEqualTo("order-service");
        verify(serviceRepository).save(any(ServiceEntity.class));
    }

    @Test
    @DisplayName("registerService throws DuplicateResourceException on existing name")
    void registerServiceThrowsDuplicate() {
        ServiceCreateRequest request = new ServiceCreateRequest(
                "order-service",
                "Duplicate description",
                "ACTIVE"
        );

        when(serviceRepository.existsByServiceName("order-service")).thenReturn(true);

        assertThatThrownBy(() -> serviceManagementService.registerService(request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("order-service");

        verify(serviceRepository, never()).save(any());
    }

    @Test
    @DisplayName("getServiceById returns service when found")
    void getServiceByIdFound() {
        when(serviceRepository.findById(sampleId)).thenReturn(Optional.of(sampleEntity));

        ServiceResponse response = serviceManagementService.getServiceById(sampleId);

        assertThat(response.id()).isEqualTo(sampleId);
        assertThat(response.serviceName()).isEqualTo("order-service");
    }

    @Test
    @DisplayName("getServiceById throws ResourceNotFoundException when not found")
    void getServiceByIdNotFound() {
        UUID unknownId = UUID.randomUUID();
        when(serviceRepository.findById(unknownId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> serviceManagementService.getServiceById(unknownId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(unknownId.toString());
    }

    @Test
    @DisplayName("getAllServices returns list of all services")
    void getAllServices() {
        when(serviceRepository.findAll()).thenReturn(List.of(sampleEntity));

        List<ServiceResponse> list = serviceManagementService.getAllServices();

        assertThat(list).hasSize(1);
        assertThat(list.get(0).serviceName()).isEqualTo("order-service");
    }

    @Test
    @DisplayName("updateService successfully updates fields")
    void updateServiceSuccess() {
        ServiceUpdateRequest request = new ServiceUpdateRequest(
                "order-service-v2",
                "Updated description",
                "DEGRADED"
        );

        when(serviceRepository.findById(sampleId)).thenReturn(Optional.of(sampleEntity));
        when(serviceRepository.existsByServiceName("order-service-v2")).thenReturn(false);
        when(serviceRepository.save(any(ServiceEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ServiceResponse response = serviceManagementService.updateService(sampleId, request);

        assertThat(response.serviceName()).isEqualTo("order-service-v2");
        assertThat(response.serviceDescription()).isEqualTo("Updated description");
        assertThat(response.serviceStatus()).isEqualTo("DEGRADED");
    }

    @Test
    @DisplayName("deleteService successfully deletes existing service")
    void deleteServiceSuccess() {
        when(serviceRepository.existsById(sampleId)).thenReturn(true);

        serviceManagementService.deleteService(sampleId);

        verify(serviceRepository).deleteById(sampleId);
    }

    @Test
    @DisplayName("deleteService throws ResourceNotFoundException on unknown ID")
    void deleteServiceNotFound() {
        UUID unknownId = UUID.randomUUID();
        when(serviceRepository.existsById(unknownId)).thenReturn(false);

        assertThatThrownBy(() -> serviceManagementService.deleteService(unknownId))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(serviceRepository, never()).deleteById(any());
    }

    @Test
    @DisplayName("registerService rejects demo=true for non-demo service when environment is not 'demo'")
    void registerServiceRejectsUnauthorizedDemoFlag() {
        ServiceCreateRequest request = new ServiceCreateRequest(
                "billing-service",
                "Real billing API",
                "ACTIVE",
                "http://localhost:8090",
                "http://localhost:8090/actuator/health",
                true,
                "production"
        );

        when(serviceRepository.existsByServiceName("billing-service")).thenReturn(false);

        assertThatThrownBy(() -> serviceManagementService.registerService(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("demo=true")
                .hasMessageContaining("billing-service");

        verify(serviceRepository, never()).save(any());
    }

    @Test
    @DisplayName("registerService accepts demo=true for built-in demo service or when environment is 'demo'")
    void registerServiceAllowsBuiltInOrDemoEnvironment() {
        ServiceCreateRequest builtInReq = new ServiceCreateRequest(
                "payment-service",
                "Demo payment",
                "ACTIVE",
                null,
                null,
                true,
                null
        );
        when(serviceRepository.existsByServiceName("payment-service")).thenReturn(false);
        when(serviceRepository.save(any(ServiceEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ServiceResponse builtInResp = serviceManagementService.registerService(builtInReq);
        assertThat(builtInResp.demo()).isTrue();

        ServiceCreateRequest envDemoReq = new ServiceCreateRequest(
                "sandbox-service",
                "Sandbox demo",
                "ACTIVE",
                null,
                null,
                true,
                "demo"
        );
        when(serviceRepository.existsByServiceName("sandbox-service")).thenReturn(false);

        ServiceResponse envDemoResp = serviceManagementService.registerService(envDemoReq);
        assertThat(envDemoResp.demo()).isTrue();
    }

    @Test
    @DisplayName("updateService rejects demo=true for non-demo service without environment='demo'")
    void updateServiceRejectsUnauthorizedDemoFlag() {
        ServiceEntity realEntity = ServiceEntity.builder()
                .id(sampleId)
                .serviceName("billing-service")
                .serviceStatus("ACTIVE")
                .demo(false)
                .build();
        ServiceUpdateRequest request = new ServiceUpdateRequest(
                "billing-service",
                "Updated",
                "ACTIVE",
                null,
                null,
                true,
                "production"
        );

        when(serviceRepository.findById(sampleId)).thenReturn(Optional.of(realEntity));

        assertThatThrownBy(() -> serviceManagementService.updateService(sampleId, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("demo=true");

        verify(serviceRepository, never()).save(any());
    }
}
