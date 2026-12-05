package com.tracenest.health;

import com.tracenest.entity.HealthCheckRecordEntity;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.HealthCheckRecordRepository;
import com.tracenest.repository.ServiceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class HealthCheckRecordRepositoryTest {

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private HealthCheckRecordRepository historyRepository;

    @Test
    @DisplayName("Queries service health check history newest-first and deletes expired records")
    void historyQueryAndRetentionCleanup() {
        ServiceEntity svc = serviceRepository.save(ServiceEntity.builder()
                .serviceName("inventory-service")
                .serviceStatus("ACTIVE")
                .healthStatus(ServiceHealthStatus.UNKNOWN)
                .build());

        Instant now = Instant.now();
        historyRepository.save(HealthCheckRecordEntity.builder()
                .service(svc)
                .status(ServiceHealthStatus.DOWN)
                .httpStatusCode(503)
                .responseTimeMs(210L)
                .errorMessage("HTTP 503")
                .checkedAt(now.minus(9, ChronoUnit.DAYS))
                .build());
        historyRepository.save(HealthCheckRecordEntity.builder()
                .service(svc)
                .status(ServiceHealthStatus.UP)
                .httpStatusCode(200)
                .responseTimeMs(25L)
                .checkedAt(now.minus(1, ChronoUnit.HOURS))
                .build());
        historyRepository.save(HealthCheckRecordEntity.builder()
                .service(svc)
                .status(ServiceHealthStatus.UP)
                .httpStatusCode(200)
                .responseTimeMs(18L)
                .checkedAt(now.minus(5, ChronoUnit.MINUTES))
                .build());

        Specification<HealthCheckRecordEntity> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("service").get("id"), svc.getId()),
                cb.greaterThanOrEqualTo(root.get("checkedAt"), now.minus(2, ChronoUnit.HOURS))
        );

        List<HealthCheckRecordEntity> recent = historyRepository.findAll(
                spec,
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "checkedAt"))
        ).getContent();

        assertThat(recent).hasSize(2);
        assertThat(recent.get(0).getResponseTimeMs()).isEqualTo(18L);
        assertThat(recent.get(1).getResponseTimeMs()).isEqualTo(25L);

        long deleted = historyRepository.deleteExpiredBefore(now.minus(7, ChronoUnit.DAYS));
        assertThat(deleted).isEqualTo(1L);
        assertThat(historyRepository.count()).isEqualTo(2L);
    }
}
