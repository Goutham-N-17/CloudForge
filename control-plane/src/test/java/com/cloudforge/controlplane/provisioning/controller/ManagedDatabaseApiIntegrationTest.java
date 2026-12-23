package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResult;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseService;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Requests for managed databases: ownership, idempotency, limits
 * and pages. No managed server is configured, so nothing here may
 * need one.
 */
class ManagedDatabaseApiIntegrationTest
        extends ProvisioningApiTestSupport {

    @Autowired
    private ManagedDatabaseService service;

    // ========================================================
    // Requests
    // ========================================================

    @Test
    void shouldStoreARequestOnceForARepeatedKey() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID key = UUID.randomUUID();

        JsonNode created = read(requestDatabase(
                project, token, key, databaseBody("orders")
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));

        assertThat(created.get("project").asText()).isEqualTo(project);
        assertThat(created.get("name").asText()).isEqualTo("orders");
        assertThat(created.get("status").asText())
                .isEqualTo("REQUESTED");
        assertThat(created.get("storageBytes").asLong())
                .isEqualTo(STORAGE_BYTES);
        for (String field : List.of(
                "errorCode", "readyAt", "deletedAt"
        )) {
            assertThat(created.get(field).isNull()).isTrue();
        }

        assertThat(read(requestDatabase(
                project, token, key, databaseBody("orders")
        ).andExpect(status().isOk()))).isEqualTo(created);

        // The operator can repeat it too: the key is of the project.
        assertThat(read(requestDatabase(
                project, OPERATOR_TOKEN, key, databaseBody("orders")
        ).andExpect(status().isOk()))).isEqualTo(created);

        assertThat(read(inspect(project, token, id(created))
                .andExpect(status().isOk()))).isEqualTo(created);

        Map<String, Object> changed = databaseBody("orders");
        changed.put("storageBytes", STORAGE_BYTES * 2);

        requestDatabase(project, token, key, changed)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("IDEMPOTENCY_CONFLICT"));

        assertThat(databaseRows(project)).isEqualTo(1);
    }

    @Test
    void shouldGenerateTheServerNamesFromTheIdentifier()
            throws Exception {

        String project = newProject();
        UUID id = id(requested(
                project, projectToken(project), "orders"
        ));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM managed_databases WHERE id = ?",
                id
        );
        String suffix = id.toString().replace("-", "");

        assertThat(row.get("database_name"))
                .isEqualTo("cfdb_" + suffix);
        assertThat(row.get("role_name"))
                .isEqualTo("cfrole_" + suffix);
        assertThat(row.get("attempt_count")).isEqualTo(0);
        assertThat(row.get("next_attempt_at"))
                .isEqualTo(row.get("created_at"));
        assertThat(row.get("operation_id")).isNull();
    }

    @Test
    void shouldAcceptANameOnceWhileItsDatabaseExists()
            throws Exception {

        String project = newProject();
        String token = projectToken(project);
        JsonNode first = requested(project, token, "orders");

        requestDatabase(
                project, token, UUID.randomUUID(), databaseBody("orders")
        )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("DATABASE_NAME_IN_USE"));

        // Another project is not affected.
        String other = newProject();
        requested(other, projectToken(other), "orders");

        markDeleted(first);

        assertThat(id(requested(project, token, "orders")))
                .isNotEqualTo(id(first));
        assertThat(databaseRows(project)).isEqualTo(2);
    }

    @Test
    void shouldLimitTheDatabasesOfAProject() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        List<JsonNode> databases = new ArrayList<>();

        for (int i = 0; i < MAX_DATABASES; i++) {
            databases.add(requested(project, token, "db-" + i));
        }

        requestDatabase(
                project, token, UUID.randomUUID(), databaseBody("more")
        )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("DATABASE_LIMIT_REACHED"));

        markDeleted(databases.getFirst());
        requested(project, token, "more");
    }

    @ParameterizedTest
    @CsvSource({
            "name, Orders",
            "name, a_b",
            "name, 'x\"; DROP TABLE nodes; --'",
            "name,",
            "storageBytes, 0",
            "storageBytes, -67108864",
            "storageBytes, 67108865",
            "storageBytes, 9223372036854775807",
            "storageBytes,"
    })
    void shouldRejectAnInvalidValue(String field, String value)
            throws Exception {

        String project = newProject();
        String token = projectToken(project);
        Map<String, Object> body = databaseBody("orders");

        body.put(field, value != null && field.equals("storageBytes")
                ? (Object) Long.valueOf(value)
                : value);

        String answer = requestDatabase(
                project, token, UUID.randomUUID(), body
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code")
                        .value("VALIDATION_FAILED"))
                .andReturn().getResponse().getContentAsString();

        assertThat(answer).doesNotContain("DROP TABLE");
        assertThat(databaseRows(project)).isZero();
    }

    @Test
    void shouldRejectUnknownFieldsAndMissingKey() throws Exception {

        String project = newProject();
        String token = projectToken(project);

        for (String field : List.of(
                "databaseName", "roleName", "owner", "host", "status"
        )) {
            Map<String, Object> body = databaseBody("orders");
            body.put(field, "postgres");

            requestDatabase(project, token, UUID.randomUUID(), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("INVALID_REQUEST"));
        }

        send(
                post(databases(project))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(
                                databaseBody("orders")
                        )),
                token
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(databaseRows(project)).isZero();
    }

    // ========================================================
    // Ownership
    // ========================================================

    @Test
    void shouldKeepProjectsApart() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID key = UUID.randomUUID();
        JsonNode database = read(requestDatabase(
                project, token, key, databaseBody("orders")
        ).andExpect(status().isAccepted()));

        String other = newProject();
        String otherToken = projectToken(other);

        // The same answer for a project that does not exist. Its name
        // is never created, and its denied requests leave audit rows
        // that the cleanup removes with the other projects.
        String missing = newProject();

        for (String foreign : List.of(project, missing)) {

            for (var response : List.of(
                    send(get(databases(foreign)), otherToken),
                    inspect(foreign, otherToken, id(database)),
                    requestDatabase(
                            foreign,
                            otherToken,
                            UUID.randomUUID(),
                            databaseBody("mine")
                    )
            )) {
                response.andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code")
                                .value("ACCESS_DENIED"))
                        .andExpect(jsonPath("$.message")
                                .value("Project access denied"));
            }
        }

        // Its identifier and key mean nothing in another project.
        inspect(other, otherToken, id(database))
                .andExpect(status().isNotFound());

        assertThat(id(read(requestDatabase(
                other, otherToken, key, databaseBody("invoices")
        ).andExpect(status().isAccepted()))))
                .isNotEqualTo(id(database));

        assertThat(databaseRows(project)).isEqualTo(1);
        assertThat(databaseRows(other)).isEqualTo(1);

        inspect(project, OPERATOR_TOKEN, id(database))
                .andExpect(status().isOk());
    }

    @Test
    void shouldReportWhatDoesNotExist() throws Exception {

        String project = newProject();
        String token = projectToken(project);

        inspect(project, token, UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("RESOURCE_NOT_FOUND"));
        inspect(project, token, "not-a-uuid")
                .andExpect(status().isBadRequest());

        String missing = newProject();
        send(get(databases(missing)), OPERATOR_TOKEN)
                .andExpect(status().isNotFound());
        requestDatabase(
                missing,
                OPERATOR_TOKEN,
                UUID.randomUUID(),
                databaseBody("orders")
        ).andExpect(status().isNotFound());
    }

    // ========================================================
    // Pages
    // ========================================================

    @Test
    void shouldPageInTheOrderOfTheRequests() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        List<String> expected = new ArrayList<>();

        for (int i = 0; i < 5; i++) {
            JsonNode database = requested(project, token, "db-" + i);
            expected.add(id(database).toString());
            markDeleted(database);
        }

        assertThat(pages(project, token)).isEqualTo(expected);

        // Equal times are ordered by the identifier.
        jdbc.update(
                """
                UPDATE managed_databases d
                SET created_at = (
                    SELECT MIN(created_at)
                    FROM managed_databases
                    WHERE project_id = d.project_id
                )
                WHERE project_id = (
                    SELECT id FROM projects WHERE name = ?
                )
                """,
                project
        );
        Collections.sort(expected);
        assertThat(pages(project, token)).isEqualTo(expected);

        assertThat(read(send(
                get(databases(project) + "?limit=5"),
                token
        )).get("nextAfter").isNull()).isTrue();
    }

    @Test
    void shouldRejectAnInvalidPage() throws Exception {

        String project = newProject();
        String token = projectToken(project);

        for (String query : List.of(
                "limit=0", "limit=101", "limit=x", "after=x"
        )) {
            send(get(databases(project) + "?" + query), token)
                    .andExpect(status().isBadRequest());
        }

        String other = newProject();
        UUID foreign = id(requested(
                other, projectToken(other), "orders"
        ));

        send(get(databases(project) + "?after=" + foreign), token)
                .andExpect(status().isNotFound());
    }

    // ========================================================
    // Competing requests
    // ========================================================

    @Test
    void shouldStoreOneIntentForCompetingRepetitions()
            throws Exception {

        String project = newProject();
        projectToken(project);
        ManagedDatabaseRequest request =
                request(UUID.randomUUID(), project, "orders");

        Callable<Object> call = () -> service.request(request);
        List<Object> results = runConcurrently(
                Collections.nCopies(8, call)
        );

        assertThat(results).allMatch(
                ManagedDatabaseResult.class::isInstance
        );
        assertThat(results.stream()
                .map(ManagedDatabaseResult.class::cast)
                .filter(ManagedDatabaseResult::created)).hasSize(1);
        assertThat(results.stream()
                .map(ManagedDatabaseResult.class::cast)
                .map(ManagedDatabaseResult::database)
                .distinct()).hasSize(1);
        assertThat(databaseRows(project)).isEqualTo(1);
    }

    @Test
    void shouldAcceptOneOfCompetingContentsForAKey()
            throws Exception {

        String project = newProject();
        projectToken(project);
        UUID key = UUID.randomUUID();

        List<Object> results = runConcurrently(
                IntStream.range(0, 6)
                        .<Callable<Object>>mapToObj(i -> () ->
                                service.request(request(
                                        key, project, "db-" + i
                                )))
                        .toList()
        );

        assertThat(results.stream()
                .filter(IdempotencyConflictException.class::isInstance))
                .hasSize(5);
        assertThat(databaseRows(project)).isEqualTo(1);
    }

    @Test
    void shouldKeepNamesAndLimitForCompetingRequests()
            throws Exception {

        String sameName = newProject();
        String manyNames = newProject();
        projectToken(sameName);
        projectToken(manyNames);

        List<Object> names = runConcurrently(
                IntStream.range(0, 6)
                        .<Callable<Object>>mapToObj(i -> () ->
                                service.request(request(
                                        UUID.randomUUID(),
                                        sameName,
                                        "orders"
                                )))
                        .toList()
        );
        List<Object> limits = runConcurrently(
                IntStream.range(0, 8)
                        .<Callable<Object>>mapToObj(i -> () ->
                                service.request(request(
                                        UUID.randomUUID(),
                                        manyNames,
                                        "db-" + i
                                )))
                        .toList()
        );

        assertThat(rejections(names)).hasSize(5).containsOnly(
                ProvisioningException.Reason.DATABASE_NAME_IN_USE
        );
        assertThat(rejections(limits)).hasSize(8 - MAX_DATABASES)
                .containsOnly(ProvisioningException.Reason
                        .DATABASE_LIMIT_REACHED);
        assertThat(databaseRows(sameName)).isEqualTo(1);
        assertThat(databaseRows(manyNames)).isEqualTo(MAX_DATABASES);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static UUID id(JsonNode database) {
        return UUID.fromString(database.get("databaseId").asText());
    }

    /** Reads five databases in pages of two. */
    private List<String> pages(String project, String token)
            throws Exception {

        List<String> databases = new ArrayList<>();
        String after = "";

        for (int expected : new int[] {2, 2, 1}) {

            JsonNode page = read(send(
                    get(databases(project) + "?limit=2" + after),
                    token
            ).andExpect(status().isOk()));

            assertThat(page.get("databases")).hasSize(expected);
            page.get("databases").forEach(database ->
                    databases.add(id(database).toString()));

            assertThat(page.get("nextAfter").isNull())
                    .isEqualTo(expected == 1);
            after = "&after=" + page.get("nextAfter").asText();
        }

        return databases;
    }

    private static List<ProvisioningException.Reason> rejections(
            List<Object> results
    ) {
        return results.stream()
                .filter(ProvisioningException.class::isInstance)
                .map(ProvisioningException.class::cast)
                .map(ProvisioningException::getReason)
                .toList();
    }

    private static ManagedDatabaseRequest request(
            UUID key,
            String project,
            String name
    ) {
        return new ManagedDatabaseRequest(
                key,
                project,
                name,
                STORAGE_BYTES
        );
    }

    /** Ends the lifecycle without a provisioning worker. */
    private void markDeleted(JsonNode database) {
        jdbc.update(
                """
                UPDATE managed_databases
                SET status = 'DELETED',
                    next_attempt_at = NULL,
                    deleted_at = updated_at
                WHERE id = ?
                """,
                id(database)
        );
    }
}
