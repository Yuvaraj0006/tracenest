package com.tracenest.health.scheduler;

import com.tracenest.health.dto.ServiceHealthResponse;
import com.tracenest.health.model.HealthMonitoringProperties;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.health.service.ServiceHealthMonitoringService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * ServiceHealthScheduler – Periodically executes bounded asynchronous health checks
 * for all registered microservices when monitoring scheduling is enabled.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ServiceHealthScheduler {

    private final ServiceHealthMonitoringService healthMonitoringService;
    private final HealthMonitoringProperties properties;

    @Scheduled(
            fixedDelayString = "${tracenest.health-monitoring.scheduler.fixed-delay-ms:30000}",
            initialDelayString = "${tracenest.health-monitoring.scheduler.initial-delay-ms:10000}"
    )
    public void runScheduledHealthChecks() {
        if (!properties.getScheduler().isEnabled()) {
            return;
        }

        try {
            List<ServiceHealthResponse> results = healthMonitoringService.checkAllServices(false);
            if (!results.isEmpty()) {
                long downCount = results.stream()
                        .filter(s -> s.healthStatus() == ServiceHealthStatus.DOWN)
                        .count();
                long degradedCount = results.stream()
                        .filter(s -> s.healthStatus() == ServiceHealthStatus.DEGRADED)
                        .count();
                log.debug(
                        "Scheduled health sweep finished: total={}, down={}, degraded={}",
                        results.size(), downCount, degradedCount
                );
            }
        } catch (Exception ex) {
            log.error("Scheduled service health sweep failed safely: {}", ex.getMessage());
        }
    }

    @Scheduled(
            fixedDelayString = "${tracenest.health-monitoring.history.cleanup-fixed-delay-ms:3600000}",
            initialDelayString = "${tracenest.health-monitoring.history.cleanup-initial-delay-ms:60000}"
    )
    public void purgeExpiredHealthHistory() {
        if (!properties.getScheduler().isEnabled()) {
            return;
        }
        try {
            long deleted = healthMonitoringService.purgeExpiredHistory();
            if (deleted > 0) {
                log.info("Purged {} expired health check history record(s)", deleted);
            }
        } catch (Exception ex) {
            log.error("Scheduled health history cleanup failed safely: {}", ex.getMessage());
        }
    }
}
