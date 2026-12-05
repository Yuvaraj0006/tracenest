package com.tracenest.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * TraceNestHealthIndicator – Custom Spring Actuator health indicator.
 *
 * <p>Registered automatically by Spring Boot because it implements
 * {@link HealthIndicator} and is annotated with {@code @Component}.
 * It appears at {@code GET /actuator/health} under the key
 * {@code "traceNest"}.</p>
 *
 * <p>Currently reports a simple UP status with application metadata.
 * Future steps will add real connectivity checks (database, message broker, etc.).</p>
 */
@Component
public class TraceNestHealthIndicator implements HealthIndicator {

    @Override
    public Health health() {
        return Health.up()
                .withDetail("service", "tracenest-backend")
                .withDetail("description", "Smart Microservices Observability Platform")
                .build();
    }
}
