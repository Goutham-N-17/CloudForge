package com.cloudforge.controlplane.provisioning.database;

import org.flywaydb.core.Flyway;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Applies V7 to an isolated PostgreSQL schema that exists only for
 * the duration of one test, and checks what its constraints refuse.
 */
@SpringBootTest
@ActiveProfiles("test")
class StorageAllocationSchemaTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    private final String schema = "migration_test_"
            + UUID.randomUUID().toString().replace("-", "");

    private final UUID project = UUID.randomUUID();

    @AfterEach
    void removeIsolatedSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }

    @Test
    void shouldUpgradeVersionSixAndKeepTheCapacityOfItsDatabases() {

        assertThat(migrateTo("6")).isEqualTo(6);
        insertProject();
        UUID requested = insertRequest(64);
        UUID ready = insertRequest(128);
        UUID deleted = insertRequest(256);
        change(ready, "status = 'READY', next_attempt_at = NULL,"
                + " ready_at = created_at");
        change(deleted, "status = 'DELETED', next_attempt_at = NULL,"
                + " deleted_at = created_at");

        assertThat(migrateTo("7")).isEqualTo(1);
        assertThat(migrateTo("7")).isZero();

        assertThat(jdbc.queryForMap(
                "SELECT name, backend, capacity_bytes FROM " + schema
                        + ".storage_pools"
        )).isEqualTo(Map.of(
                "name", "managed-postgres",
                "backend", "MANAGED_POSTGRES",
                "capacity_bytes", 192L
        ));

        List<Map<String, Object>> allocations = jdbc.queryForList(
                "SELECT a.managed_database_id, a.status,"
                        + " a.requested_bytes,"
                        + " a.backend_reference = d.database_name AS named,"
                        + " a.project_id"
                        + " FROM " + schema + ".storage_allocations a"
                        + " JOIN " + schema + ".managed_databases d"
                        + " ON d.id = a.managed_database_id"
                        + " ORDER BY a.requested_bytes"
        );
        assertThat(allocations).containsExactly(
                Map.of(
                        "managed_database_id", requested,
                        "status", "RESERVED",
                        "requested_bytes", 64L,
                        "named", true,
                        "project_id", project
                ),
                Map.of(
                        "managed_database_id", ready,
                        "status", "ATTACHED",
                        "requested_bytes", 128L,
                        "named", true,
                        "project_id", project
                )
        );
    }

    @Test
    void shouldUpgradeVersionSixWithoutDatabasesAndWithoutAPool() {

        assertThat(migrateTo("6")).isEqualTo(6);
        insertProject();

        assertThat(migrateTo("7")).isEqualTo(1);

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + schema + ".storage_pools",
                Long.class
        )).isZero();
        assertThat(jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_name <> 'flyway_schema_history'
                """,
                Long.class,
                schema
        )).isEqualTo(17);
    }

    @Test
    void shouldKeepOneAllocationPerDatabaseAndKeepItsDatabase() {

        prepare();
        UUID pool = insertPool();
        UUID database = insertRequest(64);
        insertAllocation(pool, database);

        assertThatThrownBy(() -> insertAllocation(pool, database))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "\"uq_storage_allocations_database\""
                );
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM " + schema + ".managed_databases"
                        + " WHERE id = ?",
                database
        ))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "\"fk_storage_allocations_database\""
                );
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM " + schema + ".storage_pools WHERE id = ?",
                pool
        ))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"fk_storage_allocations_pool\"");
    }

    @Test
    void shouldAcceptEveryStateOfAnAllocation() {

        prepare();
        UUID pool = insertPool();

        for (String state : new String[] {
                "status = 'RESERVED'",
                "status = 'ATTACHED'",
                "status = 'ATTACHED', used_bytes = 0, measured_at = now()",
                "status = 'RELEASED', released_at = created_at",
                "status = 'RELEASED', released_at = now(),"
                        + " used_bytes = 8192, measured_at = now()"
        }) {
            UUID allocation = insertAllocation(pool, insertRequest(64));
            assertThat(changeAllocation(allocation, state))
                    .as(state)
                    .isEqualTo(1);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "backend_reference | backend_reference = '/var/lib/data'",
            "backend_reference | backend_reference = 'cfdb_x'",
            "requested | requested_bytes = 0",
            "used | used_bytes = -1, measured_at = now()",
            "measurement | used_bytes = 1",
            "measurement | measured_at = now()",
            "status | status = 'DELETED'",
            "released | status = 'RELEASED'",
            "released | released_at = now()",
            "times | updated_at = created_at - interval '1 s'",
            "times | status = 'RELEASED',"
                    + " released_at = created_at - interval '1 s'"
    })
    void shouldRefuseAnInvalidAllocation(String constraint, String change) {

        prepare();
        UUID allocation = insertAllocation(insertPool(), insertRequest(64));

        assertThatThrownBy(() -> changeAllocation(allocation, change))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "\"ck_storage_allocations_" + constraint + "\""
                );
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "name | name = '../pool'",
            "name | name = 'Pool'",
            "backend | backend = 'LOOP_DEVICE'",
            "capacity | capacity_bytes = 0",
            "times | updated_at = created_at - interval '1 s'"
    })
    void shouldRefuseAnInvalidPool(String constraint, String change) {

        prepare();
        UUID pool = insertPool();

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE " + schema + ".storage_pools SET " + change
                        + " WHERE id = ?",
                pool
        ))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "\"ck_storage_pools_" + constraint + "\""
                );
    }

    // ========================================================
    // Helpers
    // ========================================================

    private void prepare() {
        assertThat(migrateTo("7")).isEqualTo(7);
        insertProject();
    }

    private void insertProject() {
        jdbc.update(
                "INSERT INTO " + schema
                        + ".projects VALUES (?, 'shop', now())",
                project
        );
    }

    private UUID insertPool() {

        UUID id = UUID.randomUUID();

        jdbc.update(
                "INSERT INTO " + schema + ".storage_pools VALUES"
                        + " (?, 'managed-postgres', 'MANAGED_POSTGRES',"
                        + " 1073741824, now(), now())",
                id
        );

        return id;
    }

    private UUID insertRequest(long storageBytes) {

        UUID id = UUID.randomUUID();
        String suffix = id.toString().replace("-", "");

        jdbc.update(
                "INSERT INTO " + schema + ".managed_databases ("
                        + "id, project_id, name, storage_bytes,"
                        + " idempotency_key, request_fingerprint,"
                        + " database_name, role_name, status,"
                        + " next_attempt_at, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, repeat('0', 64),"
                        + " ?, ?, 'REQUESTED', now(), now(), now())",
                id,
                project,
                "db-" + suffix,
                storageBytes,
                UUID.randomUUID(),
                "cfdb_" + suffix,
                "cfrole_" + suffix
        );

        return id;
    }

    private UUID insertAllocation(UUID pool, UUID database) {

        UUID id = UUID.randomUUID();

        jdbc.update(
                "INSERT INTO " + schema + ".storage_allocations ("
                        + "id, pool_id, project_id, managed_database_id,"
                        + " backend_reference, requested_bytes, status,"
                        + " created_at, updated_at)"
                        + " SELECT ?, ?, project_id, id, database_name,"
                        + " storage_bytes, 'RESERVED', now(), now()"
                        + " FROM " + schema + ".managed_databases"
                        + " WHERE id = ?",
                id,
                pool,
                database
        );

        return id;
    }

    private int change(UUID id, String assignments) {
        return jdbc.update(
                "UPDATE " + schema + ".managed_databases SET "
                        + assignments + " WHERE id = ?",
                id
        );
    }

    private int changeAllocation(UUID id, String assignments) {
        return jdbc.update(
                "UPDATE " + schema + ".storage_allocations SET "
                        + assignments + " WHERE id = ?",
                id
        );
    }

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
}
