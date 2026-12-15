package com.cloudforge.controlplane.workload.controller;

import com.cloudforge.controlplane.deployment.service.DeploymentService;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Complete workload inventories of Node Agents through HTTP.
 */
@AutoConfigureMockMvc
class WorkloadInventoryApiIntegrationTest
        extends WorkloadDatabaseTestSupport {

    private static final String INVENTORY =
            "/api/v1/agents/{node}/workloads/inventory";

    private static final String STATUS =
            "/api/v1/agents/{node}/workloads/status";

    private static final String CONTAINER = "a".repeat(64);

    private static final List<String> COUNTS = List.of(
            "matching", "missing", "mismatched", "uncertain",
            "unexpected", "untracked", "resolvedCommands"
    );

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private DeploymentService deployments;

    // ========================================================
    // A. Reconciliation gate
    // ========================================================

    @Test
    void shouldReconcileNodeWhoseContainersAreAllTracked()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID running = deploy("running");
        UUID missing = deploy("missing");
        requireReconciliation(nodeId);

        JsonNode response = read(inventory(nodeId, credential, 4,
                List.of(container(running, "RUNNING", CONTAINER, null)),
                List.of(), 0)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL, "no-store")));

        assertCounts(response, 1, 1, 0, 0, 0, 0, 0);
        assertThat(response.get("nodeId").asText())
                .isEqualTo(nodeId.toString());
        assertThat(response.get("acceptedSequence").asLong())
                .isEqualTo(4);
        assertThat(response.get("reconciliationRequired").asBoolean())
                .isFalse();
        assertThat(response.size()).isEqualTo(11);

        assertThat(reconciliationRequired(nodeId)).isFalse();
        assertThat(lastReportSequence(nodeId)).isEqualTo(4);
        assertThat(observation(running))
                .isEqualTo("RUNNING " + CONTAINER + " 4");
        assertThat(observation(missing)).isEqualTo("ABSENT null 4");
        assertThat(inventoryEvents(running)).isEqualTo(1);
        assertThat(inventoryEvents(missing)).isEqualTo(1);
    }

    @Test
    void shouldKeepNodeUnreconciledWithUnidentifiedContainer()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        requireReconciliation(nodeId);

        JsonNode response = read(inventory(
                nodeId, credential, 1, List.of(), List.of(), 2)
                .andExpect(status().isOk()));

        assertCounts(response, 0, 0, 0, 0, 0, 2, 0);
        assertThat(response.get("reconciliationRequired").asBoolean())
                .isTrue();
        assertThat(reconciliationRequired(nodeId)).isTrue();
        assertThat(lastReportSequence(nodeId)).isEqualTo(1);
    }

    /**
     * A running or undetermined container of no workload may use
     * resources that no reservation accounts for.
     */
    @Test
    void shouldKeepNodeUnreconciledWithForeignActiveContainers()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        requireReconciliation(nodeId);

        JsonNode running = read(inventory(nodeId, credential, 1,
                List.of(container(UUID.randomUUID(), "RUNNING",
                        CONTAINER, null)),
                List.of(), 0));
        JsonNode paused = read(inventory(nodeId, credential, 2,
                List.of(),
                List.of(undetermined(UUID.randomUUID())), 0));

        assertCounts(running, 0, 0, 0, 0, 1, 1, 0);
        assertCounts(paused, 0, 0, 0, 0, 1, 1, 0);
        assertThat(reconciliationRequired(nodeId)).isTrue();

        // A stopped foreign container uses nothing.
        JsonNode exited = read(inventory(nodeId, credential, 3,
                List.of(container(UUID.randomUUID(), "EXITED",
                        CONTAINER, 0)),
                List.of(), 0));

        assertCounts(exited, 0, 0, 0, 0, 1, 0, 0);
        assertThat(reconciliationRequired(nodeId)).isFalse();
    }

    @Test
    void shouldNotRequireReconciliationAgain() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);

        JsonNode response = read(inventory(nodeId, credential, 1,
                List.of(), List.of(), 1));

        assertCounts(response, 0, 0, 0, 0, 0, 1, 0);
        assertThat(response.get("reconciliationRequired").asBoolean())
                .isFalse();
        assertThat(reconciliationRequired(nodeId)).isFalse();
    }

    // ========================================================
    // B. Comparison
    // ========================================================

    @Test
    void shouldClassifyWorkloadsOfTheNode() throws Exception {

        UUID nodeId = createNode(2000, 2048);
        String credential = issueCredential(nodeId);
        UUID created = deploy("created");
        UUID paused = deploy("paused");
        UUID older = deploy("older");
        requireReconciliation(nodeId);

        JsonNode response = read(inventory(nodeId, credential, 1,
                List.of(
                        container(created, "CREATED", CONTAINER, null),
                        observation(older, 2, "RUNNING",
                                CONTAINER, null)),
                List.of(undetermined(paused)), 0));

        // Each workload has a reservation, so all are tracked.
        assertCounts(response, 0, 0, 2, 1, 0, 0, 0);
        assertThat(reconciliationRequired(nodeId)).isFalse();

        assertThat(observation(created))
                .isEqualTo("CREATED " + CONTAINER + " 1");
        assertThat(observedState(paused)).isNull();
        assertThat(observedState(older)).isNull();
    }

    @Test
    void shouldWriteEventOnlyForChangedObservation() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        report(nodeId, credential, 1, workloadId)
                .andExpect(status().isOk());

        inventory(nodeId, credential, 2,
                List.of(container(workloadId, "RUNNING",
                        CONTAINER, null)),
                List.of(), 0)
                .andExpect(status().isOk());

        assertThat(inventoryEvents(workloadId)).isZero();
        assertThat(observation(workloadId))
                .isEqualTo("RUNNING " + CONTAINER + " 2");
    }

    @Test
    void shouldNotRevealOrChangeWorkloadsOfOtherNodes()
            throws Exception {

        createNode(250, 64);
        UUID foreign = deploy("web");
        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);

        JsonNode response = read(inventory(nodeId, credential, 1,
                List.of(container(foreign, "EXITED", CONTAINER, 1)),
                List.of(), 0));

        assertCounts(response, 0, 0, 0, 0, 1, 0, 0);
        assertThat(observedState(foreign)).isNull();
    }

    // ========================================================
    // C. Rejected inventories
    // ========================================================

    @Test
    void shouldShareSequenceWithStatusReports() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");
        requireReconciliation(nodeId);

        report(nodeId, credential, 5, workloadId)
                .andExpect(status().isOk());

        for (long sequence : new long[] {5, 4}) {
            inventory(nodeId, credential, sequence,
                    List.of(), List.of(), 0)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STALE_REPORT"));
        }

        assertThat(reconciliationRequired(nodeId)).isTrue();

        inventory(nodeId, credential, 6, List.of(), List.of(), 0)
                .andExpect(status().isOk());

        report(nodeId, credential, 6, workloadId)
                .andExpect(status().isConflict());
    }

    @Test
    void shouldRejectInvalidInventoryWithoutChange() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");
        requireReconciliation(nodeId);

        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int index = 0; index < 501; index++) {
            tooMany.add(container(UUID.randomUUID(), "EXITED",
                    CONTAINER, 0));
        }

        List<byte[]> bodies = List.of(
                body(1, 1, List.of(container(workloadId, "ABSENT",
                        null, null)), List.of(), 0),
                body(1, 1, List.of(container(workloadId, "RUNNING",
                        CONTAINER, null)),
                        List.of(undetermined(workloadId)), 0),
                body(1, 1, List.of(), List.of(), -1),
                body(1, 1, tooMany, List.of(), 0)
        );

        for (byte[] body : bodies) {
            mvc.perform(post(INVENTORY, nodeId)
                            .header(HttpHeaders.AUTHORIZATION,
                                    "Bearer " + credential)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }

        mvc.perform(post(INVENTORY, nodeId)
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer " + credential)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registrationEpoch\":1,\"sequence\":1,"
                                + "\"containers\":[],\"undetermined\":[]}"))
                .andExpect(status().isBadRequest());

        inventory(nodeId, credential, 1, List.of(), List.of(), 0,
                2).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("REGISTRATION_EPOCH_MISMATCH"));

        mvc.perform(post(INVENTORY, nodeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(1, 1, List.of(), List.of(), 0)))
                .andExpect(status().isUnauthorized());

        assertThat(reconciliationRequired(nodeId)).isTrue();
        assertThat(lastReportSequence(nodeId)).isZero();
        assertThat(observedState(workloadId)).isNull();
    }

    @Test
    void shouldAcceptOnlyOneOfConcurrentInventoriesWithSameSequence()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        requireReconciliation(nodeId);
        List<Callable<Integer>> calls = new ArrayList<>();

        for (int index = 0; index < 2; index++) {
            calls.add(() -> inventory(nodeId, credential, 1,
                    List.of(), List.of(), 0)
                    .andReturn()
                    .getResponse()
                    .getStatus());
        }

        assertThat(runConcurrently(calls))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(reconciliationRequired(nodeId)).isFalse();
    }

    // ========================================================
    // Helpers
    // ========================================================

    private UUID deploy(String application) {
        return deployments
                .deploy(request(application, LIMITS, null))
                .workloadId();
    }

    private void requireReconciliation(UUID nodeId) {
        jdbc.update(
                "UPDATE nodes SET reconciliation_required = TRUE"
                        + " WHERE id = ?",
                nodeId
        );
    }

    private static Map<String, Object> observation(
            UUID workloadId,
            long generation,
            String state,
            String runtimeId,
            Integer exitCode
    ) {
        Map<String, Object> observation = new LinkedHashMap<>();
        observation.put("workloadId", workloadId);
        observation.put("generation", generation);
        observation.put("state", state);
        observation.put("runtimeId", runtimeId);
        observation.put("exitCode", exitCode);
        return observation;
    }

    private static Map<String, Object> container(
            UUID workloadId,
            String state,
            String runtimeId,
            Integer exitCode
    ) {
        return observation(workloadId, 1, state, runtimeId, exitCode);
    }

    private static Map<String, Object> undetermined(UUID workloadId) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("workloadId", workloadId);
        entry.put("generation", 1);
        return entry;
    }

    private byte[] body(
            long epoch,
            long sequence,
            List<Map<String, Object>> containers,
            List<Map<String, Object>> undetermined,
            int unidentified
    ) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("registrationEpoch", epoch);
        body.put("sequence", sequence);
        body.put("containers", containers);
        body.put("undetermined", undetermined);
        body.put("unidentifiedContainers", unidentified);

        return json.writeValueAsBytes(body);
    }

    private ResultActions inventory(
            UUID nodeId,
            String credential,
            long sequence,
            List<Map<String, Object>> containers,
            List<Map<String, Object>> undetermined,
            int unidentified
    ) throws Exception {
        return inventory(nodeId, credential, sequence, containers,
                undetermined, unidentified, 1);
    }

    private ResultActions inventory(
            UUID nodeId,
            String credential,
            long sequence,
            List<Map<String, Object>> containers,
            List<Map<String, Object>> undetermined,
            int unidentified,
            long epoch
    ) throws Exception {

        return mvc.perform(post(INVENTORY, nodeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(epoch, sequence, containers,
                        undetermined, unidentified)));
    }

    private ResultActions report(
            UUID nodeId,
            String credential,
            long sequence,
            UUID workloadId
    ) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("registrationEpoch", 1);
        body.put("sequence", sequence);
        body.put("observations", List.of(container(
                workloadId, "RUNNING", CONTAINER, null)));

        return mvc.perform(post(STATUS, nodeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)));
    }

    private static void assertCounts(JsonNode response, int... counts) {

        List<Integer> actual = new ArrayList<>();
        COUNTS.forEach(name -> actual.add(response.get(name).asInt()));

        List<Integer> expected = new ArrayList<>();
        for (int count : counts) {
            expected.add(count);
        }

        assertThat(actual).as(String.join(", ", COUNTS))
                .isEqualTo(expected);
    }

    private boolean reconciliationRequired(UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT reconciliation_required FROM nodes WHERE id = ?",
                Boolean.class,
                nodeId
        );
    }

    private long lastReportSequence(UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT last_report_sequence FROM nodes WHERE id = ?",
                Long.class,
                nodeId
        );
    }

    private String observation(UUID workloadId) {
        return jdbc.queryForObject(
                """
                SELECT observed_state || ' '
                       || COALESCE(runtime_id, 'null') || ' '
                       || observed_sequence
                FROM workloads
                WHERE id = ?
                """,
                String.class,
                workloadId
        );
    }

    private String observedState(UUID workloadId) {
        return jdbc.queryForObject(
                "SELECT observed_state FROM workloads WHERE id = ?",
                String.class,
                workloadId
        );
    }

    private long inventoryEvents(UUID workloadId) {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM workload_events
                WHERE workload_id = ? AND source = 'INVENTORY'
                """,
                Long.class,
                workloadId
        );
    }

    private JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andReturn()
                .getResponse()
                .getContentAsByteArray());
    }
}
