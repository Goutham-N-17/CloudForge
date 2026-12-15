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
import java.util.HashMap;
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
 * Workload status reports of Node Agents through HTTP.
 */
@AutoConfigureMockMvc
class WorkloadStatusApiIntegrationTest
        extends WorkloadDatabaseTestSupport {

    private static final String STATUS =
            "/api/v1/agents/{node}/workloads/status";

    private static final String FIRST_CONTAINER = "a".repeat(64);

    private static final String SECOND_CONTAINER = "b".repeat(64);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private DeploymentService deployments;

    // ========================================================
    // A. Accepted reports
    // ========================================================

    @Test
    void shouldRecordEventOnlyWhenObservationChanges()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        assertResults(
                report(nodeId, credential, 1, 3,
                        running(workloadId, FIRST_CONTAINER)),
                nodeId, 3, Map.of(workloadId, "RECORDED")
        );
        assertObservation(workloadId, "RUNNING", FIRST_CONTAINER,
                null, 3);

        assertResults(
                report(nodeId, credential, 1, 4,
                        running(workloadId, FIRST_CONTAINER)),
                nodeId, 4, Map.of(workloadId, "UNCHANGED")
        );
        assertObservation(workloadId, "RUNNING", FIRST_CONTAINER,
                null, 4);
        assertThat(events(workloadId)).isEqualTo(1);

        assertResults(
                report(nodeId, credential, 1, 5,
                        exited(workloadId, FIRST_CONTAINER, 137)),
                nodeId, 5, Map.of(workloadId, "RECORDED")
        );
        assertResults(
                report(nodeId, credential, 1, 6,
                        running(workloadId, SECOND_CONTAINER)),
                nodeId, 6, Map.of(workloadId, "RECORDED")
        );
        assertResults(
                report(nodeId, credential, 1, 7, absent(workloadId)),
                nodeId, 7, Map.of(workloadId, "RECORDED")
        );

        assertObservation(workloadId, "ABSENT", null, null, 7);
        assertThat(events(workloadId)).isEqualTo(4);
        assertThat(eventHistory(workloadId)).containsExactly(
                "RUNNING " + FIRST_CONTAINER + " null 3",
                "EXITED " + FIRST_CONTAINER + " 137 5",
                "RUNNING " + SECOND_CONTAINER + " null 6",
                "ABSENT null null 7"
        );
        assertThat(lastReportSequence(nodeId)).isEqualTo(7);
    }

    @Test
    void shouldAnswerInRequestOrderForSeveralWorkloads()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID first = deploy("first");
        UUID second = deploy("second");
        UUID third = deploy("third");
        UUID unknown = UUID.randomUUID();

        report(nodeId, credential, 1, 1,
                running(second, SECOND_CONTAINER))
                .andExpect(status().isOk());

        JsonNode response = read(report(nodeId, credential, 1, 2,
                running(third, FIRST_CONTAINER),
                observation(unknown, 1, "ABSENT", null, null),
                running(second, SECOND_CONTAINER),
                observation(first, 2, "ABSENT", null, null))
                .andExpect(status().isOk()));

        List<String> results = new ArrayList<>();
        response.get("results").forEach(result -> results.add(
                result.get("workloadId").asText() + " "
                        + result.get("outcome").asText()));

        assertThat(results).containsExactly(
                third + " RECORDED",
                unknown + " UNKNOWN_WORKLOAD",
                second + " UNCHANGED",
                first + " STALE_GENERATION"
        );
        assertThat(observedState(first)).isNull();
    }

    @Test
    void shouldIgnoreObservationOfOtherGeneration()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        assertResults(
                report(nodeId, credential, 1, 1, observation(
                        workloadId, 2, "RUNNING",
                        FIRST_CONTAINER, null)),
                nodeId, 1, Map.of(workloadId, "STALE_GENERATION")
        );

        assertThat(observedState(workloadId)).isNull();
        assertThat(events(workloadId)).isZero();

        // The sequence is used even when nothing was recorded.
        assertThat(lastReportSequence(nodeId)).isEqualTo(1);
    }

    /**
     * Workloads of other nodes look exactly like unknown ones.
     */
    @Test
    void shouldNotRevealWorkloadsOfOtherNodes() throws Exception {

        UUID owner = createNode(250, 64);
        UUID workloadId = deploy("web");
        UUID other = createNode(1000, 1024);
        String otherCredential = issueCredential(other);
        UUID unknown = UUID.randomUUID();

        assertResults(
                report(other, otherCredential, 1, 1,
                        running(workloadId, FIRST_CONTAINER),
                        running(unknown, SECOND_CONTAINER)),
                other, 1,
                Map.of(
                        workloadId, "UNKNOWN_WORKLOAD",
                        unknown, "UNKNOWN_WORKLOAD"
                )
        );

        assertThat(observedState(workloadId)).isNull();
        assertThat(events(workloadId)).isZero();
        assertThat(lastReportSequence(owner)).isZero();
    }

    // ========================================================
    // B. Rejected reports
    // ========================================================

    @Test
    void shouldRejectRepeatedAndOlderSequences() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        report(nodeId, credential, 1, 5,
                running(workloadId, FIRST_CONTAINER))
                .andExpect(status().isOk());

        for (long sequence : new long[] {5, 4, 1}) {
            assertError(
                    report(nodeId, credential, 1, sequence,
                            absent(workloadId)),
                    409, "STALE_REPORT"
            );
        }

        assertObservation(workloadId, "RUNNING", FIRST_CONTAINER,
                null, 5);
        assertThat(events(workloadId)).isEqualTo(1);
        assertThat(lastReportSequence(nodeId)).isEqualTo(5);
    }

    @Test
    void shouldRejectOtherRegistrationEpoch() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        assertError(
                report(nodeId, credential, 2, 1,
                        running(workloadId, FIRST_CONTAINER)),
                409, "REGISTRATION_EPOCH_MISMATCH"
        );

        assertThat(observedState(workloadId)).isNull();
        assertThat(lastReportSequence(nodeId)).isZero();
    }

    @Test
    void shouldRequireCredentialOfTheNode() throws Exception {

        UUID nodeId = createNode(250, 64);
        UUID workloadId = deploy("web");
        UUID other = createNode(1000, 1024);
        String otherCredential = issueCredential(other);
        byte[] body = body(1, 1, running(workloadId, FIRST_CONTAINER));

        for (String authorization : new String[] {
                null,
                "Bearer wrong",
                "Bearer " + otherCredential
        }) {
            var request = post(STATUS, nodeId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body);

            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }

            ResultActions response = mvc.perform(request);

            if (authorization != null
                    && authorization.endsWith(otherCredential)) {
                response.andExpect(status().isForbidden());
            } else {
                response.andExpect(status().isUnauthorized());
            }
        }

        // A node that does not exist looks like a wrong credential.
        report(UUID.randomUUID(), otherCredential, 1, 1,
                absent(workloadId))
                .andExpect(status().isUnauthorized());

        assertThat(observedState(workloadId)).isNull();
        assertThat(lastReportSequence(nodeId)).isZero();
        assertThat(lastReportSequence(other)).isZero();
    }

    @Test
    void shouldRejectDisabledAndRemovedNodes() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");

        jdbc.update(
                "UPDATE nodes SET status = 'DISABLED' WHERE id = ?",
                nodeId
        );
        assertError(
                report(nodeId, credential, 1, 1,
                        running(workloadId, FIRST_CONTAINER)),
                403, "ACCESS_DENIED"
        );

        jdbc.update(
                """
                UPDATE nodes
                SET status = 'REMOVED', removed_at = created_at
                WHERE id = ?
                """,
                nodeId
        );
        assertError(
                report(nodeId, credential, 1, 1,
                        running(workloadId, FIRST_CONTAINER)),
                403, "ACCESS_DENIED"
        );

        assertThat(observedState(workloadId)).isNull();
        assertThat(lastReportSequence(nodeId)).isZero();
    }

    @Test
    void shouldRejectInvalidReportsWithoutChange() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");
        String id = workloadId.toString();

        String observation = "{\"workloadId\":\"" + id
                + "\",\"generation\":1,";

        // Bodies that cannot be read as a report at all.
        Map<String, String> bodies = new LinkedHashMap<>();
        bodies.put("{", "INVALID_REQUEST");
        bodies.put(report(observation
                        + "\"state\":\"STOPPED\","
                        + "\"runtimeId\":null,\"exitCode\":null}"),
                "INVALID_REQUEST");
        bodies.put(report(observation
                        + "\"state\":\"ABSENT\","
                        + "\"runtimeId\":null,\"exitCode\":null,"
                        + "\"extra\":1}"),
                "INVALID_REQUEST");
        bodies.put("{\"registrationEpoch\":1,\"sequence\":\"1\","
                        + "\"observations\":[" + observation
                        + "\"state\":\"ABSENT\","
                        + "\"runtimeId\":null,\"exitCode\":null}]}",
                "INVALID_REQUEST");

        // Readable reports that break a rule.
        bodies.put("{\"registrationEpoch\":1,\"sequence\":1,"
                        + "\"observations\":[]}",
                "VALIDATION_FAILED");
        bodies.put("{\"registrationEpoch\":1,\"sequence\":1}",
                "VALIDATION_FAILED");
        bodies.put(report(observation
                        + "\"state\":\"RUNNING\","
                        + "\"runtimeId\":null,\"exitCode\":null}"),
                "VALIDATION_FAILED");
        bodies.put(new String(body(1, 1, absent(workloadId),
                        absent(workloadId))),
                "VALIDATION_FAILED");

        for (Map.Entry<String, String> body : bodies.entrySet()) {
            mvc.perform(post(STATUS, nodeId)
                            .header(HttpHeaders.AUTHORIZATION,
                                    "Bearer " + credential)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body.getKey()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value(body.getValue()));
        }

        assertThat(observedState(workloadId)).isNull();
        assertThat(lastReportSequence(nodeId)).isZero();
    }

    /**
     * The node lock lets only one of two reports with the same
     * sequence through.
     */
    @Test
    void shouldAcceptOnlyOneOfConcurrentReportsWithSameSequence()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID workloadId = deploy("web");
        List<Callable<Integer>> calls = new ArrayList<>();

        for (String container : List.of(
                FIRST_CONTAINER, SECOND_CONTAINER)) {
            calls.add(() -> report(nodeId, credential, 1, 1,
                    running(workloadId, container))
                    .andReturn()
                    .getResponse()
                    .getStatus());
        }

        assertThat(runConcurrently(calls))
                .containsExactlyInAnyOrder(200, 409);
        assertThat(events(workloadId)).isEqualTo(1);
        assertThat(lastReportSequence(nodeId)).isEqualTo(1);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static String report(String observation) {
        return "{\"registrationEpoch\":1,\"sequence\":1,"
                + "\"observations\":[" + observation + "]}";
    }

    private UUID deploy(String application) {
        return deployments
                .deploy(request(application, LIMITS, null))
                .workloadId();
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

    private static Map<String, Object> running(
            UUID workloadId,
            String runtimeId
    ) {
        return observation(workloadId, 1, "RUNNING", runtimeId, null);
    }

    private static Map<String, Object> exited(
            UUID workloadId,
            String runtimeId,
            int exitCode
    ) {
        return observation(
                workloadId, 1, "EXITED", runtimeId, exitCode);
    }

    private static Map<String, Object> absent(UUID workloadId) {
        return observation(workloadId, 1, "ABSENT", null, null);
    }

    @SafeVarargs
    private byte[] body(
            long epoch,
            long sequence,
            Map<String, Object>... observations
    ) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("registrationEpoch", epoch);
        body.put("sequence", sequence);
        body.put("observations", List.of(observations));

        return json.writeValueAsBytes(body);
    }

    @SafeVarargs
    private ResultActions report(
            UUID nodeId,
            String credential,
            long epoch,
            long sequence,
            Map<String, Object>... observations
    ) throws Exception {

        return mvc.perform(post(STATUS, nodeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(epoch, sequence, observations)));
    }

    private void assertResults(
            ResultActions response,
            UUID nodeId,
            long sequence,
            Map<UUID, String> expected
    ) throws Exception {

        JsonNode body = read(response
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));

        assertThat(body.get("nodeId").asText())
                .isEqualTo(nodeId.toString());
        assertThat(body.get("registrationEpoch").asLong())
                .isEqualTo(1);
        assertThat(body.get("acceptedSequence").asLong())
                .isEqualTo(sequence);
        assertThat(body.size()).isEqualTo(4);

        Map<UUID, String> outcomes = new HashMap<>();
        body.get("results").forEach(result -> outcomes.put(
                UUID.fromString(result.get("workloadId").asText()),
                result.get("outcome").asText()));

        assertThat(outcomes).isEqualTo(expected);
    }

    private static void assertError(
            ResultActions response,
            int status,
            String code
    ) throws Exception {

        response.andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private void assertObservation(
            UUID workloadId,
            String state,
            String runtimeId,
            Integer exitCode,
            long sequence
    ) {
        Map<String, Object> row = jdbc.queryForMap(
                """
                SELECT observed_state, runtime_id, exit_code,
                       observed_epoch, observed_sequence,
                       observed_at IS NOT NULL AS observed
                FROM workloads
                WHERE id = ?
                """,
                workloadId
        );

        assertThat(row.get("observed_state")).isEqualTo(state);
        assertThat(row.get("runtime_id")).isEqualTo(runtimeId);
        assertThat(row.get("exit_code")).isEqualTo(exitCode);
        assertThat(row.get("observed_epoch")).isEqualTo(1L);
        assertThat(row.get("observed_sequence")).isEqualTo(sequence);
        assertThat(row.get("observed")).isEqualTo(true);
    }

    private String observedState(UUID workloadId) {
        return jdbc.queryForObject(
                "SELECT observed_state FROM workloads WHERE id = ?",
                String.class,
                workloadId
        );
    }

    private long events(UUID workloadId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM workload_events"
                        + " WHERE workload_id = ?",
                Long.class,
                workloadId
        );
    }

    private List<String> eventHistory(UUID workloadId) {
        return jdbc.queryForList(
                """
                SELECT observed_state || ' '
                       || COALESCE(runtime_id, 'null') || ' '
                       || COALESCE(exit_code::text, 'null') || ' '
                       || report_sequence
                FROM workload_events
                WHERE workload_id = ? AND source = 'STATUS_REPORT'
                ORDER BY id
                """,
                String.class,
                workloadId
        );
    }

    private long lastReportSequence(UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT last_report_sequence FROM nodes WHERE id = ?",
                Long.class,
                nodeId
        );
    }

    private JsonNode read(ResultActions response) throws Exception {
        return json.readTree(response.andReturn()
                .getResponse()
                .getContentAsByteArray());
    }
}
