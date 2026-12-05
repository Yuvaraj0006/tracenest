package com.tracenest.persistence;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies schema parity between PostgreSQL Flyway migrations (`classpath:db/migration`)
 * and H2 compatibility migrations (`classpath:db/h2`) so schemas cannot diverge silently.
 */
class MigrationParityTest {

    @Test
    @DisplayName("PostgreSQL (db/migration) and H2 (db/h2) Flyway migrations produce matching tables and columns")
    void postgresAndH2MigrationsProduceMatchingSchema() throws Exception {
        Map<String, Set<String>> pgSchema = migrateAndInspectPostgres();
        Map<String, Set<String>> h2Schema = migrateAndInspectH2();

        assertThat(pgSchema).isNotEmpty();
        assertThat(h2Schema.keySet()).isEqualTo(pgSchema.keySet());

        for (String table : pgSchema.keySet()) {
            assertThat(h2Schema.get(table))
                    .as("Columns for table '%s'", table)
                    .isEqualTo(pgSchema.get(table));
        }
    }

    private Map<String, Set<String>> migrateAndInspectPostgres() throws Exception {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.builder().start()) {
            String url = postgres.getJdbcUrl("postgres", "postgres");
            Flyway.configure()
                    .dataSource(url, "postgres", "postgres")
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();

            try (Connection conn = postgres.getPostgresDatabase().getConnection()) {
                return readSchemaColumns(conn, "public");
            }
        }
    }

    private Map<String, Set<String>> migrateAndInspectH2() throws Exception {
        String h2Url = "jdbc:h2:mem:parity_check;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        Flyway.configure()
                .dataSource(h2Url, "sa", "")
                .locations("classpath:db/h2")
                .load()
                .migrate();

        try (Connection conn = DriverManager.getConnection(h2Url, "sa", "")) {
            return readSchemaColumns(conn, "PUBLIC");
        }
    }

    private Map<String, Set<String>> readSchemaColumns(Connection conn, String schemaName) throws Exception {
        Map<String, Set<String>> tables = new TreeMap<>();
        try (ResultSet rs = conn.getMetaData().getColumns(null, schemaName, "%", "%")) {
            while (rs.next()) {
                String table = rs.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                if ("flyway_schema_history".equals(table)) {
                    continue;
                }
                String column = rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT);
                tables.computeIfAbsent(table, unused -> new TreeSet<>()).add(column);
            }
        }
        return tables;
    }
}
