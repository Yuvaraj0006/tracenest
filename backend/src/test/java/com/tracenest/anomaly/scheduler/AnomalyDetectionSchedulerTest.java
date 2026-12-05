package com.tracenest.anomaly.scheduler;

import com.tracenest.anomaly.dto.DetectionRunResponse;
import com.tracenest.anomaly.model.AnomalyDetectionProperties;
import com.tracenest.anomaly.service.AnomalyDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnomalyDetectionSchedulerTest {

    @Mock
    private AnomalyDetectionService detectionService;

    private AnomalyDetectionProperties properties;
    private AnomalyDetectionScheduler scheduler;

    @BeforeEach
    void setUp() {
        properties = new AnomalyDetectionProperties();
        scheduler = new AnomalyDetectionScheduler(detectionService, properties);
    }

    @Test
    @DisplayName("Scheduler triggers detection on initial cycle when enabled")
    void schedulerTriggersOnInitialRun() {
        when(detectionService.getLastProcessedAt()).thenReturn(null);
        when(detectionService.runDetection()).thenReturn(
                new DetectionRunResponse(Instant.now(), 10, 20, 1, 0, false, List.of())
        );

        scheduler.runPeriodicDetection();

        verify(detectionService, times(1)).runDetection();
    }

    @Test
    @DisplayName("Scheduler skips execution when disabled via configuration")
    void schedulerSkipsWhenDisabled() {
        properties.getScheduler().setEnabled(false);

        scheduler.runPeriodicDetection();

        verifyNoInteractions(detectionService);
    }

    @Test
    @DisplayName("Scheduler skips redundant cycle when window has not elapsed and no new telemetry arrived")
    void schedulerSkipsWhenNoNewTelemetry() {
        when(detectionService.getLastProcessedAt()).thenReturn(Instant.now().minusSeconds(30));
        when(detectionService.hasNewTelemetrySinceLastRun()).thenReturn(false);

        scheduler.runPeriodicDetection();

        verify(detectionService, never()).runDetection();
    }

    @Test
    @DisplayName("Scheduler isolates runtime exceptions without crashing caller or application")
    void schedulerIsolatesExceptions() {
        when(detectionService.getLastProcessedAt()).thenReturn(null);
        when(detectionService.runDetection()).thenThrow(new RuntimeException("Simulated DB timeout"));

        assertThatCode(() -> scheduler.runPeriodicDetection()).doesNotThrowAnyException();
    }
}
