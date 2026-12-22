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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Applies V5 to an isolated PostgreSQL schema that exists only for
 * the duration of one test, and checks what its constraints refuse.
 */
@SpringBootTest
@ActiveProfiles("test")
class ManagedDatabaseSchemaTest {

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
    void shouldUpgradeVersionFourAndKeepItsRows() {

        assertThat(migrateTo("4")).isEqualTo(4);
        insertProject();

        assertThat(migrateTo("5")).isEqualTo(1);
        assertThat(migrateTo("5")).isZero();

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + schema
                        + ".projects WHERE id = ?",
                Long.class,
                project
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE table_schema = ?
                  AND table_name <> 'flyway_schema_history'
                """,
                Long.class,
                schema
        )).isEqualTo(15);
    }

    @Test
    void shouldUpgradeVersionFiveAndKeepItsRows() {

        assertThat(migrateTo("5")).isEqualTo(5);
        insertProject();
        UUID ready = insertRequest();
        change(ready, "status = 'READY', next_attempt_at = NULL,"
                + " ready_at = created_at");

        assertThat(migrateTo("6")).isEqualTo(1);
        assertThat(migrateTo("6")).isZero();

        assertThat(jdbc.queryForObject(
                "SELECT status || ':' || (credentials_issued_at IS NULL)"
                        + " FROM " + schema + ".managed_databases"
                        + " WHERE id = ?",
                String.class,
                ready
        )).isEqualTo("READY:true");
    }

    @Test
    void shouldAcceptEveryStateOfTheLifecycle() {

        prepare();

        for (String state : new String[] {
                "status = 'REQUESTED'",
                "status = 'PROVISIONING', operation_id = id,"
                        + " operation_expires_at = now()",
                "status = 'PROVISIONING', error_code = 'SERVER_BUSY'",
                "status = 'READY', next_attempt_at = NULL,"
                        + " ready_at = created_at",
                "status = 'FAILED', next_attempt_at = NULL,"
                        + " error_code = 'SERVER_BUSY'",
                "status = 'READY', next_attempt_at = NULL,"
                        + " ready_at = created_at,"
                        + " credentials_issued_at = created_at",
                "status = 'DELETING', ready_at = created_at",
                "status = 'DELETING', ready_at = created_at,"
                        + " credentials_issued_at = now()",
                "status = 'DELETED', next_attempt_at = NULL,"
                        + " deleted_at = created_at"
        }) {
            assertThat(change(insertRequest(), state))
                    .as(state)
                    .isEqualTo(1);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "name | name = 'Orders'",
            "storage | storage_bytes = 0",
            "fingerprint | request_fingerprint = 'x'",
            "generated_names | database_name = 'postgres'",
            "generated_names | role_name = 'postgres'",
            "status | status = 'UNKNOWN', next_attempt_at = NULL",
            "error | error_code = 'SERVER_BUSY'",
            "error | status = 'FAILED', next_attempt_at = NULL",
            "error | status = 'PROVISIONING', error_code = 'password=x'",
            "operation | attempt_count = -1",
            "operation | next_attempt_at = NULL",
            "operation | status = 'READY', ready_at = created_at",
            "operation | status = 'PROVISIONING', operation_id = id",
            "operation | operation_id = id, operation_expires_at = now()",
            "lifecycle_time | updated_at = created_at - interval '1 s'",
            "lifecycle_time | status = 'READY', next_attempt_at = NULL",
            "lifecycle_time | status = 'DELETED', next_attempt_at = NULL",
            "lifecycle_time | deleted_at = created_at",
            "version | version = -1",
            "credentials | credentials_issued_at = now()",
            "credentials | status = 'READY', next_attempt_at = NULL,"
                    + " ready_at = created_at,"
                    + " credentials_issued_at = created_at - interval '1 s'"
    })
    void shouldRefuseAnInvalidRow(String constraint, String change) {

        prepare();
        UUID id = insertRequest();

        assertThatThrownBy(() -> change(id, change))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(
                        "\"ck_managed_databases_" + constraint + "\""
                );
    }

    @Test
    void shouldRefuseTokensWithoutHashOrLifetime() {

        prepare();

        for (String values : new String[] {
                "'secret', now(), now() + interval '1 day', NULL",
                "repeat('a', 64), now(), now(), NULL",
                "repeat('a', 64), now(), now() + interval '1 day',"
                        + " now() - interval '1 day'"
        }) {
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO " + schema + ".project_access_tokens"
                            + " VALUES (?, ?, " + values + ")",
                    UUID.randomUUID(),
                    project
            ))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("ck_project_access_tokens_");
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private void prepare() {
        assertThat(migrateTo("6")).isEqualTo(6);
        insertProject();
    }

    private void insertProject() {
        jdbc.update(
                "INSERT INTO " + schema
                        + ".projects VALUES (?, 'shop', now())",
                project
        );
    }

    private UUID insertRequest() {

        UUID id = UUID.randomUUID();
        String suffix = id.toString().replace("-", "");

        jdbc.update(
                "INSERT INTO " + schema + ".managed_databases ("
                        + "id, project_id, name, storage_bytes,"
                        + " idempotency_key, request_fingerprint,"
                        + " database_name, role_name, status,"
                        + " next_attempt_at, created_at, updated_at)"
                        + " VALUES (?, ?, ?, 1, ?, repeat('0', 64),"
                        + " ?, ?, 'REQUESTED', now(), now(), now())",
                id,
                project,
                "db-" + suffix,
                UUID.randomUUID(),
                "cfdb_" + suffix,
                "cfrole_" + suffix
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
