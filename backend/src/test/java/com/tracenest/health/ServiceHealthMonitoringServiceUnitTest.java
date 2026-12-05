package com.tracenest.health;

import com.tracenest.entity.HealthCheckRecordEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.health.client.ServiceHealthProbeClient;
import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.model.HealthProbeResult;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import com.tracenest.health.service.ServiceHealthSnapshotStore;
import com.tracenest.repository.HealthCheckRecordRepository;
import com.tracenest.repository.ServiceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServiceHealthMonitoringServiceUnitTest {

    @Mock
    private ServiceRepository serviceRepository;

    @Mock
    private HealthCheckRecordRepository historyRepository;

    @Mock
    private ServiceHealthProbeClient probeClient;

    private ServiceHealthSnapshotStore snapshotStore;
    private ServiceHealthMonitoringService monitoringService;

    @BeforeEach
    void setUp() {
        snapshotStore = new ServiceHealthSnapshotStore();
        HealthMonitoringProperties props = new HealthMonitoringProperties();
        props.getHttp().setMaxConcurrency(3);
        monitoringService = new ServiceHealthMonitoringService(
                serviceRepository, historyRepository, probeClient, snapshotStore, props
        );
    }

    @AfterEach
    void tearDown() {
        monitoringService.shutdownExecutor();
    }

    @Test
    @DisplayName("Skips service table update when status unchanged, while always saving history record on UP")
    void skipsUnnecessaryDbWriteWhenStatusUnchangedButSavesHistory() {
        UUID id = UUID.randomUUID();
        Instant earlierCheck = Instant.now().minusSeconds(60);
        ServiceEntity alreadyUp = ServiceEntity.builder()
                .id(id)
                .serviceName("billing-service")
                .serviceStatus("ACTIVE")
                .healthCheckUrl("http://localhost:8090/actuator/health")
                .healthStatus(ServiceHealthStatus.UP)
                .lastHealthCheckAt(earlierCheck)
                .lastSuccessfulCheckAt(earlierCheck)
                .healthResponseTimeMs(12L)
                .build();

        Instant newerCheck = Instant.now();
        when(serviceRepository.findAll()).thenReturn(List.of(alreadyUp));
        when(probeClient.probe("http://localhost:8090/actuator/health"))
                .thenReturn(new HealthProbeResult(ServiceHealthStatus.UP, 18L, newerCheck, null, 200));

        var responses = monitoringService.checkAllServices(false);

        verify(serviceRepository, never()).save(any());

        ArgumentCaptor<HealthCheckRecordEntity> recordCaptor = ArgumentCaptor.forClass(HealthCheckRecordEntity.class);
        verify(historyRepository).save(recordCaptor.capture());
        HealthCheckRecordEntity savedRecord = recordCaptor.getValue();
        assertThat(savedRecord.getStatus()).isEqualTo(ServiceHealthStatus.UP);
        assertThat(savedRecord.getHttpStatusCode()).isEqualTo(200);
        assertThat(savedRecord.getResponseTimeMs()).isEqualTo(18L);
        assertThat(savedRecord.getErrorMessage()).isNull();

        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).healthStatus()).isEqualTo(ServiceHealthStatus.UP);
        assertThat(responses.get(0).responseTimeMs()).isEqualTo(18L);
    }

    @Test
    @DisplayName("Saves sanitized history record on DOWN HTTP error and timeout probes")
    void savesHistoryRecordOnDownAndTimeout() {
        UUID downId = UUID.randomUUID();
        ServiceEntity downSvc = ServiceEntity.builder()
                .id(downId)
                .serviceName("payment-service")
                .serviceStatus("ACTIVE")
                .healthCheckUrl("http://payment-service:8082/actuator/health")
                .healthStatus(ServiceHealthStatus.UNKNOWN)
                .build();

        when(serviceRepository.findById(downId)).thenReturn(Optional.of(downSvc));
        when(serviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // 1. DOWN HTTP 503
        when(probeClient.probe("http://payment-service:8082/actuator/health"))
                .thenReturn(new HealthProbeResult(
                        ServiceHealthStatus.DOWN, 42L, Instant.now(), "HTTP 503 (DOWN)", 503
                ));
        monitoringService.checkServiceHealth(downId);

        // 2. Timeout probe (null httpStatusCode)
        when(probeClient.probe("http://payment-service:8082/actuator/health"))
                .thenReturn(new HealthProbeResult(
                        ServiceHealthStatus.DOWN, 5000L, Instant.now(), "Health check timed out after 5000 ms", null
                ));
        monitoringService.checkServiceHealth(downId);

        ArgumentCaptor<HealthCheckRecordEntity> captor = ArgumentCaptor.forClass(HealthCheckRecordEntity.class);
        verify(historyRepository, times(2)).save(captor.capture());
        List<HealthCheckRecordEntity> saved = captor.getAllValues();

        assertThat(saved.get(0).getStatus()).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(saved.get(0).getHttpStatusCode()).isEqualTo(503);
        assertThat(saved.get(0).getErrorMessage()).isEqualTo("HTTP 503 (DOWN)");

        assertThat(saved.get(1).getStatus()).isEqualTo(ServiceHealthStatus.DOWN);
        assertThat(saved.get(1).getHttpStatusCode()).isNull();
        assertThat(saved.get(1).getErrorMessage()).contains("timed out");
    }
}
