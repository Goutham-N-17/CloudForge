package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.server.ManagedInventory;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Confirmed deletion and reconciliation over HTTP, with a managed
 * server whose inventory the test sets. The worker does not run.
 */
@Import(ManagedDatabaseLifecycleApiIntegrationTest.Fakes.class)
class ManagedDatabaseLifecycleApiIntegrationTest
        extends ProvisioningApiTestSupport {

    private static final String RECONCILIATION =
            "/api/v1/provisioning/reconciliation";

    @Autowired
    private InventoryServer server;

    @BeforeEach
    void reset() {
        server.roles.clear();
        server.databases.clear();
        server.failure.set(null);
    }

    // ========================================================
    // Deletion
    // ========================================================

    @Test
    void shouldDeleteOnlyWithTheRepeatedName() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = requestIn(project, token, "orders");
        ready(id);

        assertCode(remove(project, id, token, "{\"name\":\"order\"}")
                .andExpect(status().isBadRequest()), "CONFIRMATION_MISMATCH");
        assertCode(remove(project, id, token, "{}")
                .andExpect(status().isBadRequest()), "VALIDATION_FAILED");
        assertCode(remove(project, id, token,
                "{\"name\":\"orders\",\"force\":true}")
                .andExpect(status().isBadRequest()), "INVALID_REQUEST");
        assertThat(stateOf(id)).isEqualTo("READY");

        JsonNode deleting = read(remove(project, id, token,
                "{\"name\":\"orders\"}")
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(deleting.get("status").asText()).isEqualTo("DELETING");
        assertThat(deleting.get("databaseId").asText())
                .isEqualTo(id.toString());

        // Repeated, the deletion is returned as it is.
        assertThat(read(remove(project, id, token, "{\"name\":\"orders\"}")
                .andExpect(status().isOk()))).isEqualTo(deleting);

        // The password of a database that is being deleted is not
        // replaced, and the list shows the deletion.
        assertCode(send(post(databases(project) + "/" + id
                + "/credentials"), token)
                .andExpect(status().isConflict()), "DATABASE_NOT_READY");
        assertThat(read(send(get(databases(project)), token)
                .andExpect(status().isOk()))
                .get("databases").get(0).get("status").asText())
                .isEqualTo("DELETING");
    }

    @Test
    void shouldLetOnlyTheProjectAndTheOperatorDelete() throws Exception {

        String project = newProject();
        String token = projectToken(project);
        UUID id = requestIn(project, token, "orders");

        String other = newProject();
        String otherToken = projectToken(other);
        String body = "{\"name\":\"orders\"}";

        remove(project, id, otherToken, body)
                .andExpect(status().isForbidden());
        remove(project, id, null, body)
                .andExpect(status().isUnauthorized());
        assertCode(remove(other, id, otherToken, body)
                .andExpect(status().isNotFound()), "RESOURCE_NOT_FOUND");
        assertCode(remove(project, UUID.randomUUID(), token, body)
                .andExpect(status().isNotFound()), "RESOURCE_NOT_FOUND");
        assertThat(stateOf(id)).isEqualTo("REQUESTED");

        remove(project, id, OPERATOR_TOKEN, body)
                .andExpect(status().isAccepted());
        assertThat(stateOf(id)).isEqualTo("DELETING");
    }

    // ========================================================
    // Reconciliation
    // ========================================================

    @Test
    void shouldReportDifferencesWithoutChangingAnything() throws Exception {

        String project = newProject();
        String token = projectToken(project);

        // A project holds at most three databases in these tests.
        String second = newProject();
        String secondToken = projectToken(second);

        UUID present = requestIn(project, token, "present");
        UUID gone = requestIn(project, token, "gone");
        UUID failed = requestIn(project, token, "failed");
        UUID pending = requestIn(second, secondToken, "pending");
        UUID deleted = requestIn(second, secondToken, "deleted");

        ready(present);
        ready(gone);
        jdbc.update("""
                UPDATE managed_databases
                SET status = 'FAILED', next_attempt_at = NULL,
                    error_code = 'UNEXPECTED_OBJECT'
                WHERE id = ?
                """, failed);
        jdbc.update("""
                UPDATE managed_databases
                SET status = 'DELETED', next_attempt_at = NULL,
                    deleted_at = created_at
                WHERE id = ?
                """, deleted);

        marked(present, true, true);
        marked(gone, false, true);
        marked(deleted, true, true);
        UUID unknown = UUID.randomUUID();
        marked(unknown, true, false);

        // Without a marker: an interrupted creation of pending work
        // is left to the worker, anything else is reported.
        server.databases.put(name("cfdb_", pending), null);
        server.databases.put(name("cfdb_", failed), null);
        UUID stranger = UUID.randomUUID();
        server.roles.put(name("cfrole_", stranger), null);
        server.roles.put(name("cfrole_", present) + "x", null);

        Map<String, Object> before = jdbc.queryForMap(
                "SELECT COUNT(*) AS rows, MAX(updated_at) AS changed"
                        + " FROM managed_databases"
        );

        JsonNode report = read(send(get(RECONCILIATION), OPERATOR_TOKEN)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));

        assertThat(report.get("pending").asLong()).isEqualTo(
                jdbc.queryForObject("""
                        SELECT COUNT(*) FROM managed_databases
                        WHERE status IN
                            ('REQUESTED', 'PROVISIONING', 'DELETING')
                        """, Long.class)
        );
        assertThat(texts(report.get("orphaned"))).containsExactlyInAnyOrder(
                name("cfdb_", deleted),
                name("cfrole_", deleted),
                name("cfdb_", unknown)
        );
        assertThat(texts(report.get("unmarked")))
                .containsExactlyInAnyOrder(
                        name("cfrole_", stranger),
                        name("cfdb_", failed)
                );

        assertThat(report.get("missing")).hasSize(1);
        JsonNode missing = only(report.get("missing"), gone);
        assertThat(missing).isNotNull();
        assertThat(missing.get("project").asText()).isEqualTo(project);
        assertThat(missing.get("name").asText()).isEqualTo("gone");
        assertThat(texts(missing.get("objects"))).containsExactly("database");
        assertThat(only(report.get("missing"), present)).isNull();

        JsonNode failure = only(report.get("failed"), failed);
        assertThat(failure).isNotNull();
        assertThat(failure.get("errorCode").asText())
                .isEqualTo("UNEXPECTED_OBJECT");

        assertThat(jdbc.queryForMap(
                "SELECT COUNT(*) AS rows, MAX(updated_at) AS changed"
                        + " FROM managed_databases"
        )).isEqualTo(before);
    }

    @Test
    void shouldReconcileForTheOperatorOnly() throws Exception {

        String project = newProject();
        String token = projectToken(project);

        send(get(RECONCILIATION), token)
                .andExpect(status().isUnauthorized());
        send(get(RECONCILIATION), null)
                .andExpect(status().isUnauthorized());

        server.failure.set(ManagedServerException.Reason.SERVER_UNAVAILABLE);
        assertCode(send(get(RECONCILIATION), OPERATOR_TOKEN)
                .andExpect(status().isServiceUnavailable()),
                "MANAGED_SERVER_UNAVAILABLE");
    }

    // ========================================================
    // Helpers
    // ========================================================

    private UUID requestIn(String project, String token, String name)
            throws Exception {
        return UUID.fromString(
                requested(project, token, name).get("databaseId").asText()
        );
    }

    private void ready(UUID id) {
        assertThat(jdbc.update("""
                UPDATE managed_databases
                SET status = 'READY', next_attempt_at = NULL,
                    ready_at = created_at, attempt_count = 1
                WHERE id = ?
                """, id)).isEqualTo(1);
    }

    private String stateOf(UUID id) {
        return jdbc.queryForObject(
                "SELECT status FROM managed_databases WHERE id = ?",
                String.class,
                id
        );
    }

    private ResultActions remove(
            String project,
            UUID id,
            String token,
            String body
    ) throws Exception {
        return send(
                delete(databases(project) + "/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                token
        );
    }

    private void assertCode(ResultActions response, String code)
            throws Exception {
        assertThat(read(response).get("code").asText()).isEqualTo(code);
    }

    private void marked(UUID id, boolean database, boolean role) {
        String marker = "cloudforge:managed-database:" + id;
        if (database) {
            server.databases.put(name("cfdb_", id), marker);
        }
        if (role) {
            server.roles.put(name("cfrole_", id), marker);
        }
    }

    private static String name(String prefix, UUID id) {
        return prefix + id.toString().replace("-", "");
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }

    private static JsonNode only(JsonNode array, UUID id) {
        for (JsonNode item : array) {
            if (item.get("databaseId").asText().equals(id.toString())) {
                return item;
            }
        }
        return null;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @Primary
        InventoryServer inventoryTestServer() {
            return new InventoryServer();
        }
    }

    /** Reports the inventory that the test sets; changes nothing. */
    static final class InventoryServer implements ManagedServer {

        final Map<String, String> roles = new HashMap<>();

        final Map<String, String> databases = new HashMap<>();

        final AtomicReference<ManagedServerException.Reason> failure =
                new AtomicReference<>();

        @Override
        public void verify() {
            // Always usable.
        }

        @Override
        public void provision(ManagedObjects objects) {
            throw new UnsupportedOperationException("No worker here");
        }

        @Override
        public void issueCredentials(ManagedObjects objects, char[] password) {
            throw new UnsupportedOperationException("No credentials here");
        }

        @Override
        public void delete(ManagedObjects objects) {
            throw new UnsupportedOperationException("No worker here");
        }

        @Override
        public ManagedInventory inventory() {
            ManagedServerException.Reason reason = failure.get();
            if (reason != null) {
                throw new ManagedServerException(reason);
            }
            return new ManagedInventory(roles, databases);
        }

        @Override
        public Map<String, Long> databaseSizes() {
            throw new UnsupportedOperationException(
                    "Not measured in this test"
            );
        }
    }
}
