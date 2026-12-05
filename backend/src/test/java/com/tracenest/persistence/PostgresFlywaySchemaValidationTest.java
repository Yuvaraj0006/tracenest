package com.tracenest.persistence;

import com.tracenest.TraceNestApplication;
import com.tracenest.entity.ServiceEntity;
import com.tracenest.health.model.ServiceHealthStatus;
import com.tracenest.repository.ServiceRepository;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies TraceNest Flyway V1 migration and Hibernate `ddl-auto=validate`
 * against a real fresh PostgreSQL database AND a pre-populated existing database
 * with `baseline-on-migrate=true`.
 */
class PostgresFlywaySchemaValidationTest {

    @Test
    @DisplayName("Fresh PostgreSQL database runs Flyway V1__init_schema.sql and passes Hibernate validate")
    void freshPostgresPassesFlywayAndHibernateValidate() throws Exception {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.builder().start()) {
            String jdbcUrl = postgres.getJdbcUrl("postgres", "postgres");

            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(TraceNestApplication.class)
                    .web(WebApplicationType.NONE)
                    .run(
                            "--spring.profiles.active=default",
                            "--spring.datasource.url=" + jdbcUrl,
                            "--spring.datasource.username=postgres",
                            "--spring.datasource.password=postgres",
                            "--spring.datasource.driver-class-name=org.postgresql.Driver",
                            "--spring.jpa.hibernate.ddl-auto=validate",
                            "--spring.flyway.enabled=true",
                            "--spring.flyway.locations=classpath:db/migration",
                            "--tracenest.anomaly.scheduler.enabled=false",
                            "--tracenest.health-monitoring.scheduler.enabled=false",
                            "--tracenest.alerting.scheduler.enabled=false"
                    )) {

                ServiceRepository serviceRepository = context.getBean(ServiceRepository.class);
                ServiceEntity saved = serviceRepository.save(ServiceEntity.builder()
                        .serviceName("pg-validated-service")
                        .serviceDescription("Verified on real PostgreSQL")
                        .serviceStatus("ACTIVE")
                        .healthStatus(ServiceHealthStatus.UNKNOWN)
                        .build());
                assertThat(saved.getId()).isNotNull();

                try (Connection conn = postgres.getPostgresDatabase().getConnection();
                     Statement stmt = conn.createStatement()) {

                    // Verify Flyway recorded V1 migration
                    try (ResultSet rs = stmt.executeQuery(
                            "SELECT version, success FROM flyway_schema_history WHERE version = '1'")) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getBoolean("success")).isTrue();
                    }

                    // Verify all 8 application tables exist
                    Set<String> tables = new HashSet<>();
                    try (ResultSet rs = stmt.executeQuery(
                            "SELECT tablename FROM pg_tables WHERE schemaname = 'public'")) {
                        while (rs.next()) {
                            tables.add(rs.getString("tablename"));
                        }
                    }
                    assertThat(tables).contains(
                            "services", "traces", "spans", "anomalies",
                            "incidents", "alert_rules", "alerts", "notifications",
                            "flyway_schema_history"
                    );

                    // Verify key indexes exist
                    Set<String> indexes = new HashSet<>();
                    try (ResultSet rs = stmt.executeQuery(
                            "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'")) {
                        while (rs.next()) {
                            indexes.add(rs.getString("indexname"));
                        }
                    }
                    assertThat(indexes).contains(
                            "idx_traces_trace_id",
                            "idx_spans_span_id",
                            "idx_spans_parent_span_id",
                            "idx_spans_trace_id",
                            "idx_spans_start_time",
                            "idx_spans_status",
                            "idx_services_created_at",
                            "idx_incidents_created_at",
                            "idx_alert_rules_created_at",
                            "idx_alerts_created_at",
                            "idx_notifications_created_at"
                    );
                }
            }
        }
    }

    @Test
    @DisplayName("Existing populated PostgreSQL database preserves data with Flyway baseline-on-migrate")
    void existingPostgresDatabasePreservedWithBaselineOnMigrate() throws Exception {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.builder().start()) {
            try (Connection adminConn = postgres.getPostgresDatabase().getConnection();
                 Statement stmt = adminConn.createStatement()) {
                stmt.execute("CREATE DATABASE tracenest_existing");
            }

            String existingDbUrl = postgres.getJdbcUrl("postgres", "tracenest_existing");
            UUID existingServiceId = UUID.randomUUID();

            // Simulate pre-Flyway database created earlier with existing production data
            String initSql;
            try (var is = getClass().getClassLoader().getResourceAsStream("db/migration/V1__init_schema.sql")) {
                assertThat(is).isNotNull();
                initSql = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }

            try (Connection existingConn = java.sql.DriverManager.getConnection(existingDbUrl, "postgres", "postgres");
                 Statement stmt = existingConn.createStatement()) {
                stmt.execute(initSql);
                stmt.execute(
                        "INSERT INTO services (id, service_name, service_status, health_status, created_at) " +
                        "VALUES ('" + existingServiceId + "', 'legacy-order-service', 'ACTIVE', 'UP', NOW())"
                );
            }

            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(TraceNestApplication.class)
                    .web(WebApplicationType.NONE)
                    .run(
                            "--spring.profiles.active=default",
                            "--spring.datasource.url=" + existingDbUrl,
                            "--spring.datasource.username=postgres",
                            "--spring.datasource.password=postgres",
                            "--spring.datasource.driver-class-name=org.postgresql.Driver",
                            "--spring.jpa.hibernate.ddl-auto=validate",
                            "--spring.flyway.enabled=true",
                            "--spring.flyway.locations=classpath:db/migration",
                            "--spring.flyway.baseline-on-migrate=true",
                            "--spring.flyway.baseline-version=1",
                            "--tracenest.anomaly.scheduler.enabled=false",
                            "--tracenest.health-monitoring.scheduler.enabled=false",
                            "--tracenest.alerting.scheduler.enabled=false"
                    )) {

                ServiceRepository serviceRepository = context.getBean(ServiceRepository.class);
                ServiceEntity preserved = serviceRepository.findById(existingServiceId).orElseThrow();
                assertThat(preserved.getServiceName()).isEqualTo("legacy-order-service");
            }
        }
    }
}
