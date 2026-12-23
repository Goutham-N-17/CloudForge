package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP calls of an operator and of projects for managed databases.
 * Removes only the rows of its own projects.
 */
@AutoConfigureMockMvc
public abstract class ProvisioningApiTestSupport
        extends WorkloadDatabaseTestSupport {

    protected static final String OPERATOR_TOKEN =
            new SecretGenerator().generateSecret();

    protected static final int MAX_DATABASES = 3;

    protected static final long STORAGE_BYTES = 64L * 1024 * 1024;

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    private final List<String> projects = new ArrayList<>();

    @DynamicPropertySource
    static void configureProvisioning(
            DynamicPropertyRegistry registry
    ) {
        registry.add(
                "cloudforge.security.operator.token-hash",
                () -> new SecretHasher().hash(OPERATOR_TOKEN)
        );
        registry.add("cloudforge.provisioning.enabled", () -> true);
        registry.add(
                "cloudforge.provisioning.max-databases-per-project",
                () -> MAX_DATABASES
        );

        // Never contacted: the worker does not run in these tests.
        registry.add(
                "cloudforge.provisioning.server.host",
                () -> "127.0.0.1"
        );
        registry.add("cloudforge.provisioning.server.port", () -> 1);
        registry.add(
                "cloudforge.provisioning.server.password",
                () -> "unused"
        );
    }

    @AfterEach
    void removeProjects() {

        for (String project : projects) {
            for (String table : List.of(
                    "storage_allocations",
                    "managed_databases",
                    "project_access_tokens"
            )) {
                jdbc.update(
                        "DELETE FROM " + table + " WHERE project_id"
                                + " IN (SELECT id FROM projects"
                                + " WHERE name = ?)",
                        project
                );
            }
            jdbc.update("DELETE FROM projects WHERE name = ?", project);
            jdbc.update(
                    "DELETE FROM audit_events WHERE project_name = ?",
                    project
            );
        }

        // The pool is created again by the next reservation.
        jdbc.update("""
                DELETE FROM storage_pools p
                WHERE NOT EXISTS (
                    SELECT 1 FROM storage_allocations a
                    WHERE a.pool_id = p.id
                )
                """);
    }

    /** Returns an unused name and removes its project afterwards. */
    protected String newProject() {

        String project = "test-" + UUID.randomUUID();
        projects.add(project);

        return project;
    }

    protected static String databases(String project) {
        return "/api/v1/projects/" + project + "/databases";
    }

    protected static String tokens(String project) {
        return "/api/v1/projects/" + project + "/tokens";
    }

    protected ResultActions send(
            MockHttpServletRequestBuilder request,
            String token
    ) throws Exception {

        return mvc.perform(token == null
                ? request
                : request.header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + token
                ));
    }

    protected JsonNode issueToken(String project, int lifetimeDays)
            throws Exception {

        return read(send(
                post(tokens(project))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lifetimeDays\":"
                                + lifetimeDays + "}"),
                OPERATOR_TOKEN
        ).andExpect(status().isCreated()));
    }

    /** Creates the project if necessary and returns a raw token. */
    protected String projectToken(String project) throws Exception {
        return issueToken(project, 1).get("token").asText();
    }

    protected static Map<String, Object> databaseBody(String name) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("storageBytes", STORAGE_BYTES);

        return body;
    }

    protected ResultActions requestDatabase(
            String project,
            String token,
            UUID idempotencyKey,
            Map<String, Object> body
    ) throws Exception {

        return send(
                post(databases(project))
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(body)),
                token
        );
    }

    protected JsonNode requested(
            String project,
            String token,
            String name
    ) throws Exception {

        return read(requestDatabase(
                project,
                token,
                UUID.randomUUID(),
                databaseBody(name)
        ).andExpect(status().isAccepted()));
    }

    protected ResultActions inspect(
            String project,
            String token,
            Object databaseId
    ) throws Exception {
        return send(
                get(databases(project) + "/" + databaseId),
                token
        );
    }

    protected long databaseRows(String project) {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM managed_databases d
                JOIN projects p ON p.id = d.project_id
                WHERE p.name = ?
                """,
                Long.class,
                project
        );
    }

    protected JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andReturn()
                .getResponse()
                .getContentAsByteArray());
    }
}
