package com.cloudforge.controlplane.database;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The upgrade paths of the release: a fresh database and every
 * earlier schema version reach the release schema, and data of the
 * development version survives the upgrade. Each test uses an
 * isolated PostgreSQL schema that is dropped afterwards.
 */
@SpringBootTest
@ActiveProfiles("test")
class ReleaseUpgradePathTest {

    /** Schema version of the release. */
    private static final int RELEASE_VERSION = 8;

    /** Application tables of the release schema. */
    private static final long RELEASE_TABLES = 18;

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
    void shouldCreateTheReleaseSchemaInAnEmptyDatabase() {

        assertThat(migrateToLatest()).isEqualTo(RELEASE_VERSION);

        assertThat(currentVersion()).isEqualTo(RELEASE_VERSION);
        assertThat(applicationTables()).isEqualTo(RELEASE_TABLES);
        assertThat(everyMigrationSucceeded()).isTrue();

        // A repeated start has nothing left to apply.
        assertThat(migrateToLatest()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7})
    void shouldUpgradeEveryEarlierVersionToTheRelease(int version) {

        assertThat(migrateTo(version)).isEqualTo(version);

        assertThat(migrateToLatest())
                .isEqualTo(RELEASE_VERSION - version);

        assertThat(currentVersion()).isEqualTo(RELEASE_VERSION);
        assertThat(applicationTables()).isEqualTo(RELEASE_TABLES);
        assertThat(everyMigrationSucceeded()).isTrue();
    }

    @Test
    void shouldKeepDataOfTheDevelopmentVersionWhenUpgrading() {

        // The development database of the project is at version 3.
        assertThat(migrateTo(3)).isEqualTo(3);

        UUID nodeId = insertNode();
        UUID commandId = insertNoOpCommand(nodeId);

        assertThat(migrateToLatest()).isEqualTo(RELEASE_VERSION - 3);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT node_name || '/' || hostname || '/'"
                        + " || cpu_capacity_millicores || '/'"
                        + " || memory_capacity_mib"
                        + " FROM " + schema + ".nodes WHERE id = ?",
                String.class,
                nodeId
        )).isEqualTo("node/host/4000/8192");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + schema + ".commands"
                        + " WHERE id = ? AND node_id = ?"
                        + " AND command_type = 'NO_OP'",
                Long.class,
                commandId,
                nodeId
        )).isEqualTo(1L);

        // The tables of the later versions start empty.
        for (String table : new String[] {
                "projects",
                "workloads",
                "managed_databases",
                "storage_pools",
                "project_access_tokens",
                "audit_events"
        }) {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM " + schema + "." + table,
                    Long.class
            )).as(table).isZero();
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private int migrateTo(int version) {
        return flyway(String.valueOf(version)).migrate().migrationsExecuted;
    }

    private int migrateToLatest() {
        return flyway("latest").migrate().migrationsExecuted;
    }

    private int currentVersion() {
        return Integer.parseInt(
                flyway("latest").info().current().getVersion().getVersion()
        );
    }

    private boolean everyMigrationSucceeded() {
        // Flyway also records the creation of the schema; only the
        // versioned migrations count.
        MigrationInfo[] applied = Arrays.stream(
                        flyway("latest").info().applied())
                .filter(info -> !info.getType().isSynthetic())
                .toArray(MigrationInfo[]::new);
        return applied.length == RELEASE_VERSION
                && Arrays.stream(applied)
                        .allMatch(info -> info.getState().isApplied()
                                && !info.getState().isFailed());
    }

    private long applicationTables() {
        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                """,
                Long.class,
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
