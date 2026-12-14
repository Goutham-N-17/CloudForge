package com.cloudforge.controlplane.database;

import org.flywaydb.core.Flyway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the migrations to an isolated PostgreSQL schema that
 * exists only for the duration of one test.
 */
@SpringBootTest
@ActiveProfiles("test")
class WorkloadSchemaMigrationTest {

    private static final List<String> WORKLOAD_TABLES = List.of(
            "applications",
            "deployments",
            "projects",
            "releases",
            "resource_reservations",
            "workload_events",
            "workloads"
    );

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String schema = "migration_test_"
            + UUID.randomUUID().toString().replace("-", "");

    @AfterEach
    void removeIsolatedSchema() {
        jdbcTemplate.execute(
                "DROP SCHEMA IF EXISTS " + schema + " CASCADE"
        );
    }

    @Test
    void shouldInitializeEmptyDatabase() {

        assertThat(migrateTo("4")).isEqualTo(4);

        assertThat(workloadTables())
                .isEqualTo(WORKLOAD_TABLES);

        // A repeated startup has nothing left to apply.
        assertThat(migrateTo("4")).isZero();
    }

    @Test
    void shouldUpgradeExistingVersionThreeData() {

        assertThat(migrateTo("3")).isEqualTo(3);
        assertThat(workloadTables()).isEmpty();

        UUID nodeId = insertNode();
        UUID commandId = insertNoOpCommand(nodeId);

        assertThat(migrateTo("4")).isEqualTo(1);

        assertThat(workloadTables())
                .isEqualTo(WORKLOAD_TABLES);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT last_report_sequence FROM "
                        + schema + ".nodes WHERE id = ?",
                Long.class,
                nodeId
        )).isZero();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + schema + ".commands"
                        + " WHERE id = ?"
                        + " AND command_type = 'NO_OP'"
                        + " AND workload_id IS NULL",
                Long.class,
                commandId
        )).isEqualTo(1L);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private int migrateTo(String version) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target(version)
                .load()
                .migrate()
                .migrationsExecuted;
    }

    private List<String> workloadTables() {
        return jdbcTemplate.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_name IN (
                      'applications',
                      'deployments',
                      'projects',
                      'releases',
                      'resource_reservations',
                      'workload_events',
                      'workloads'
                  )
                ORDER BY table_name
                """,
                String.class,
                schema
        );
    }

    private UUID insertNode() {

        UUID nodeId = UUID.randomUUID();

        jdbcTemplate.update(
                "INSERT INTO " + schema + ".nodes ("
                        + "id, node_name, hostname, platform,"
                        + " architecture, agent_version,"
                        + " cpu_capacity_millicores,"
                        + " memory_capacity_mib, status_changed_at,"
                        + " created_at, updated_at)"
                        + " VALUES (?, 'node', 'host', 'Linux',"
                        + " 'x86_64', '0.1.0', 4000, 8192,"
                        + " NOW(), NOW(), NOW())",
                nodeId
        );

        return nodeId;
    }

    private UUID insertNoOpCommand(UUID nodeId) {

        UUID commandId = UUID.randomUUID();

        jdbcTemplate.update(
                "INSERT INTO " + schema + ".commands ("
                        + "id, node_id, command_type, payload,"
                        + " idempotency_key, initial_available_at,"
                        + " available_at, expires_at,"
                        + " created_at, updated_at)"
                        + " VALUES (?, ?, 'NO_OP', '{}', ?,"
                        + " NOW(), NOW(),"
                        + " NOW() + INTERVAL '5 minutes',"
                        + " NOW(), NOW())",
                commandId,
                nodeId,
                UUID.randomUUID()
        );

        return commandId;
    }
}
