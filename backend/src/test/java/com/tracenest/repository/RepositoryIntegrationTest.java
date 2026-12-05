package com.tracenest.repository;

import com.tracenest.entity.ServiceEntity;
import com.tracenest.entity.SpanEntity;
import com.tracenest.entity.TraceEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RepositoryIntegrationTest – Verifies JPA mappings, entity lifecycle,
 * table generation, and repository query methods against an in-memory database.
 */
@DataJpaTest
@ActiveProfiles("test")
class RepositoryIntegrationTest {

    @Autowired
    private ServiceRepository serviceRepository;

    @Autowired
    private TraceRepository traceRepository;

    @Autowired
    private SpanRepository spanRepository;

    @Test
    @DisplayName("ServiceEntity can be saved and retrieved by name")
    void testServiceEntityPersistence() {
        ServiceEntity service = ServiceEntity.builder()
                .serviceName("order-service")
                .serviceDescription("Handles customer order placement and fulfillment")
                .serviceStatus("ACTIVE")
                .build();

        ServiceEntity saved = serviceRepository.saveAndFlush(service);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();

        Optional<ServiceEntity> found = serviceRepository.findByServiceName("order-service");
        assertThat(found).isPresent();
        assertThat(found.get().getServiceName()).isEqualTo("order-service");
        assertThat(found.get().getServiceStatus()).isEqualTo("ACTIVE");

        boolean exists = serviceRepository.existsByServiceName("order-service");
        assertThat(exists).isTrue();

        List<ServiceEntity> activeServices = serviceRepository.findByServiceStatus("ACTIVE");
        assertThat(activeServices).hasSize(1);
    }

    @Test
    @DisplayName("TraceEntity and SpanEntity can be saved with relationship and queried")
    void testTraceAndSpanPersistenceWithRelationship() {
        Instant now = Instant.now();

        TraceEntity trace = TraceEntity.builder()
                .traceId("trace-abc-123")
                .serviceName("payment-service")
                .endpoint("/api/v1/payments")
                .httpMethod("POST")
                .statusCode(200)
                .durationMs(145L)
                .timestamp(now)
                .build();

        SpanEntity span1 = SpanEntity.builder()
                .spanId("span-root-001")
                .parentSpanId(null)
                .traceId("trace-abc-123")
                .serviceName("payment-service")
                .operationName("processPayment")
                .startTime(now)
                .endTime(now.plusMillis(145))
                .durationMs(145L)
                .build();

        SpanEntity span2 = SpanEntity.builder()
                .spanId("span-child-002")
                .parentSpanId("span-root-001")
                .traceId("trace-abc-123")
                .serviceName("payment-service")
                .operationName("authorizeCreditCard")
                .startTime(now.plusMillis(10))
                .endTime(now.plusMillis(100))
                .durationMs(90L)
                .build();

        trace.addSpan(span1);
        trace.addSpan(span2);

        TraceEntity savedTrace = traceRepository.saveAndFlush(trace);
        assertThat(savedTrace.getId()).isNotNull();
        assertThat(savedTrace.getSpans()).hasSize(2);

        // Query by traceId
        Optional<TraceEntity> retrievedTrace = traceRepository.findByTraceId("trace-abc-123");
        assertThat(retrievedTrace).isPresent();
        assertThat(retrievedTrace.get().getServiceName()).isEqualTo("payment-service");
        assertThat(retrievedTrace.get().getStatusCode()).isEqualTo(200);

        // Query traces by service and status code
        List<TraceEntity> matchedTraces = traceRepository.findByServiceNameAndStatusCode("payment-service", 200);
        assertThat(matchedTraces).hasSize(1);

        // Query spans by traceId
        List<SpanEntity> spansForTrace = spanRepository.findByTraceIdOrderByStartTimeAsc("trace-abc-123");
        assertThat(spansForTrace).hasSize(2);
        assertThat(spansForTrace.get(0).getSpanId()).isEqualTo("span-root-001");
        assertThat(spansForTrace.get(1).getSpanId()).isEqualTo("span-child-002");

        // Query span by spanId
        Optional<SpanEntity> retrievedSpan = spanRepository.findBySpanId("span-root-001");
        assertThat(retrievedSpan).isPresent();
        assertThat(retrievedSpan.get().getOperationName()).isEqualTo("processPayment");
    }
}
