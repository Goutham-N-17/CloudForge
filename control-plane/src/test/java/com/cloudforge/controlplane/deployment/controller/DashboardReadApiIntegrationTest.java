package com.cloudforge.controlplane.deployment.controller;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The read API of the dashboard: nodes, node metrics, the
 * deployment list and activity, projects and the overview.
 */
class DashboardReadApiIntegrationTest extends DeploymentApiTestSupport {

    // ========================================================
    // Access
    // ========================================================

    @Test
    void shouldRefuseEveryReadEndpointWithoutOperatorToken()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String nodeCredential = issueCredential(nodeId);
        UUID deployment = deployed("web");

        String[] paths = {
                "/api/v1/nodes",
                "/api/v1/nodes/" + nodeId,
                "/api/v1/nodes/" + nodeId + "/metrics",
                "/api/v1/deployments",
                "/api/v1/deployments/" + deployment + "/activity",
                "/api/v1/projects",
                "/api/v1/overview"
        };

        for (String path : paths) {
            for (String authorization : new String[] {
                    null,
                    "Bearer wrong",
                    "Bearer " + nodeCredential,
                    "Basic " + OPERATOR_TOKEN
            }) {
                MockHttpServletRequestBuilder request = get(path);
                if (authorization != null) {
                    request.header(HttpHeaders.AUTHORIZATION, authorization);
                }
                mvc.perform(request)
                        .andExpect(status().isUnauthorized())
                        .andExpect(header().string(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer"
                        ))
                        .andExpect(jsonPath("$.code")
                                .value("AUTHENTICATION_FAILED"));
            }
        }
    }

    // ========================================================
    // Nodes
    // ========================================================

    @Test
    void shouldListAndReadNodes() throws Exception {

        UUID nodeId = createNode(1000, 1024);

        JsonNode page = read(operator("/api/v1/nodes?size=100")
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(ids(page.get("nodes"), "nodeId"))
                .contains(nodeId.toString());
        assertThat(page.get("size").asInt()).isEqualTo(100);

        JsonNode ready = read(operator("/api/v1/nodes?size=100&status=READY")
                .andExpect(status().isOk()));
        assertThat(ids(ready.get("nodes"), "nodeId"))
                .contains(nodeId.toString());
        JsonNode draining = read(
                operator("/api/v1/nodes?size=100&status=DRAINING")
                        .andExpect(status().isOk())
        );
        assertThat(ids(draining.get("nodes"), "nodeId"))
                .doesNotContain(nodeId.toString());

        JsonNode node = read(operator("/api/v1/nodes/" + nodeId)
                .andExpect(status().isOk()));
        assertThat(node.get("nodeName").asText())
                .isEqualTo("workload-test-" + nodeId);
        assertThat(node.get("status").asText()).isEqualTo("READY");
        assertThat(node.get("schedulable").asBoolean()).isTrue();
        assertThat(node.get("cpuCapacityMillicores").asInt())
                .isEqualTo(1500);
    }

    @Test
    void shouldRefuseInvalidNodeQueries() throws Exception {

        operator("/api/v1/nodes?size=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        operator("/api/v1/nodes?size=101")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        operator("/api/v1/nodes?page=-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        operator("/api/v1/nodes?status=ASLEEP")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        operator("/api/v1/nodes/not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        operator("/api/v1/nodes/" + UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Node was not found"));
    }

    @Test
    void shouldReturnNodeMetricsOfTheWindowOldestFirst() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        Instant now = now();
        sample(nodeId, 1, now.minus(Duration.ofMinutes(90)), 10.0);
        sample(nodeId, 2, now.minus(Duration.ofMinutes(30)), 20.0);
        sample(nodeId, 3, now.minus(Duration.ofMinutes(10)), 30.0);
        sample(nodeId, 4, now.minus(Duration.ofMinutes(5)), 40.0);

        JsonNode series = read(operator(
                "/api/v1/nodes/" + nodeId + "/metrics?minutes=60"
        ).andExpect(status().isOk()));
        assertThat(series.get("nodeId").asText())
                .isEqualTo(nodeId.toString());
        assertThat(series.get("truncated").asBoolean()).isFalse();
        assertThat(cpu(series)).containsExactly(20.0, 30.0, 40.0);
        JsonNode first = series.get("samples").get(0);
        assertThat(first.get("memoryUsedMib").asLong()).isEqualTo(512);
        assertThat(first.get("memoryCapacityMib").asLong()).isEqualTo(1536);
        assertThat(first.get("cpuCapacityMillicores").asInt()).isEqualTo(1500);
        assertThat(first.get("diskFreeMib").isNull()).isTrue();
        assertThat(first.get("runningWorkloads").asInt()).isEqualTo(2);

        // The newest samples are kept when the limit cuts.
        JsonNode cut = read(operator(
                "/api/v1/nodes/" + nodeId + "/metrics?minutes=120&limit=2"
        ).andExpect(status().isOk()));
        assertThat(cut.get("truncated").asBoolean()).isTrue();
        assertThat(cpu(cut)).containsExactly(30.0, 40.0);

        JsonNode none = read(operator(
                "/api/v1/nodes/" + nodeId + "/metrics?minutes=1"
        ).andExpect(status().isOk()));
        assertThat(none.get("samples").size()).isZero();
    }

    @Test
    void shouldRefuseInvalidMetricQueries() throws Exception {

        UUID nodeId = createNode(1000, 1024);

        for (String query : new String[] {
                "minutes=0", "minutes=10081", "limit=0", "limit=2001"
        }) {
            operator("/api/v1/nodes/" + nodeId + "/metrics?" + query)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }
        operator("/api/v1/nodes/" + UUID.randomUUID() + "/metrics")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    // ========================================================
    // Deployments
    // ========================================================

    @Test
    void shouldListDeploymentsNewestFirstInPages() throws Exception {

        createNode(1000, 1024);
        UUID first = deployed("first", 18081);
        UUID second = deployed("second", 18082);
        UUID third = deployed("third", 18083);

        JsonNode page = read(operator(
                "/api/v1/deployments?limit=2&project=" + projectName
        ).andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(ids(page.get("deployments"), "deploymentId"))
                .containsExactly(third.toString(), second.toString());
        assertThat(page.get("nextBefore").asText())
                .isEqualTo(second.toString());

        JsonNode listed = page.get("deployments").get(0);
        assertThat(listed.get("project").asText()).isEqualTo(projectName);
        assertThat(listed.get("application").asText()).isEqualTo("third");
        assertThat(listed.get("hostPort").asInt()).isEqualTo(18083);
        assertThat(listed.get("desiredState").asText()).isEqualTo("RUNNING");
        assertThat(listed.get("lastOperation").get("type").asText())
                .isEqualTo("WORKLOAD_START");

        JsonNode last = read(operator(
                "/api/v1/deployments?limit=2&project=" + projectName
                        + "&before=" + second
        ).andExpect(status().isOk()));
        assertThat(ids(last.get("deployments"), "deploymentId"))
                .containsExactly(first.toString());
        assertThat(last.get("nextBefore").isNull()).isTrue();

        // Without a project the list holds every project.
        JsonNode all = read(operator("/api/v1/deployments?limit=100")
                .andExpect(status().isOk()));
        assertThat(ids(all.get("deployments"), "deploymentId"))
                .contains(first.toString(), second.toString(), third.toString());

        JsonNode other = read(operator(
                "/api/v1/deployments?project=other-" + UUID.randomUUID()
        ).andExpect(status().isOk()));
        assertThat(other.get("deployments").size()).isZero();
    }

    @Test
    void shouldRefuseInvalidDeploymentQueries() throws Exception {

        for (String query : new String[] {
                "limit=0",
                "limit=101",
                "project=Not%20A%20Name",
                "before=" + UUID.randomUUID()
        }) {
            operator("/api/v1/deployments?" + query)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }
        operator("/api/v1/deployments?before=not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void shouldReadDeploymentActivityNewestFirst() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        UUID workloadId = UUID.fromString(
                deployment(deployment).get("workloadId").asText()
        );
        jdbc.update(
                """
                INSERT INTO workload_events (
                    workload_id, generation, source, observed_state,
                    exit_code, registration_epoch, report_sequence,
                    recorded_at
                )
                VALUES (?, 1, 'STATUS_REPORT', 'EXITED', 137, 1, 1, ?)
                """,
                workloadId,
                Timestamp.from(now().plus(Duration.ofMinutes(1)))
        );

        JsonNode activity = read(operator(
                "/api/v1/deployments/" + deployment + "/activity"
        ).andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(activity.get("deploymentId").asText())
                .isEqualTo(deployment.toString());

        List<String> kinds = new ArrayList<>();
        activity.get("entries").forEach(entry ->
                kinds.add(entry.get("kind").asText()));
        assertThat(kinds.getFirst()).isEqualTo("STATE");
        assertThat(kinds).contains("RELEASE", "COMMAND");

        JsonNode state = activity.get("entries").get(0);
        assertThat(state.get("observedState").asText()).isEqualTo("EXITED");
        assertThat(state.get("source").asText()).isEqualTo("STATUS_REPORT");
        assertThat(state.get("exitCode").asInt()).isEqualTo(137);

        JsonNode command = entry(activity, "COMMAND");
        assertThat(command.get("commandType").asText())
                .isEqualTo("WORKLOAD_START");
        assertThat(command.get("commandStatus").asText())
                .isEqualTo("SUCCEEDED");
        assertThat(command.get("attempts").asInt()).isEqualTo(1);
        assertThat(command.get("completedAt").isNull()).isFalse();
        assertThat(command.get("releaseNumber").isNull()).isTrue();

        JsonNode release = entry(activity, "RELEASE");
        assertThat(release.get("releaseNumber").asInt()).isEqualTo(1);
        assertThat(release.get("image").asText()).isEqualTo("nginx:alpine");

        // Entries are newest first.
        Instant previous = Instant.MAX;
        for (JsonNode entry : activity.get("entries")) {
            Instant at = Instant.parse(entry.get("occurredAt").asText());
            assertThat(at).isBeforeOrEqualTo(previous);
            previous = at;
        }

        JsonNode newest = read(operator(
                "/api/v1/deployments/" + deployment + "/activity?limit=1"
        ).andExpect(status().isOk()));
        assertThat(newest.get("entries").size()).isEqualTo(1);
        assertThat(newest.get("entries").get(0).get("kind").asText())
                .isEqualTo("STATE");
    }

    @Test
    void shouldReportTheErrorCodeOfAFailedCommandInTheActivity()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID deployment = deployed("web");
        reportFailure(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "IMAGE_UNAVAILABLE"
        ).andExpect(status().isOk());

        JsonNode command = entry(read(operator(
                "/api/v1/deployments/" + deployment + "/activity"
        ).andExpect(status().isOk())), "COMMAND");
        assertThat(command.get("commandStatus").asText()).isEqualTo("FAILED");
        assertThat(command.get("errorCode").asText())
                .isEqualTo("IMAGE_UNAVAILABLE");
    }

    @Test
    void shouldRefuseInvalidActivityQueries() throws Exception {

        createNode(1000, 1024);
        UUID deployment = deployed("web");

        for (String query : new String[] {"limit=0", "limit=201"}) {
            operator("/api/v1/deployments/" + deployment
                    + "/activity?" + query)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }
        operator("/api/v1/deployments/" + UUID.randomUUID() + "/activity")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    // ========================================================
    // Projects
    // ========================================================

    @Test
    void shouldListProjectsWithWhatTheyHold() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID web = deployed("web", 18081);
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        reportRunning(nodeId, credential, web, 1);
        deployed("worker", 18082);

        JsonNode project = project(projectName);
        assertThat(project.get("applications").asLong()).isEqualTo(2);
        assertThat(project.get("deployments").asLong()).isEqualTo(2);
        assertThat(project.get("runningDeployments").asLong()).isEqualTo(1);
        assertThat(project.get("managedDatabases").asLong()).isZero();
        assertThat(project.get("createdAt").isNull()).isFalse();

        JsonNode first = read(operator("/api/v1/projects?limit=1")
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));
        assertThat(first.get("projects").size()).isEqualTo(1);
    }

    @Test
    void shouldRefuseInvalidProjectQueries() throws Exception {

        for (String query : new String[] {
                "limit=0", "limit=201", "after=Not%20A%20Name"
        }) {
            operator("/api/v1/projects?" + query)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }
    }

    // ========================================================
    // Overview
    // ========================================================

    @Test
    void shouldSummarizeThePlatform() throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID running = deployed("web", 18081);
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        reportRunning(nodeId, credential, running, 1);
        UUID failed = deployed("broken", 18082);
        reportFailure(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "IMAGE_UNAVAILABLE"
        ).andExpect(status().isOk());

        UUID lost = createNode(1000, 1024);
        jdbc.update(
                "UPDATE nodes SET status = 'UNREACHABLE',"
                        + " status_changed_at = ? WHERE id = ?",
                Timestamp.from(now()),
                lost
        );

        JsonNode overview = read(operator("/api/v1/overview")
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                )));

        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        assertThat(LocalDate.parse(overview.get("from").asText()))
                .isEqualTo(today.minusDays(13));

        JsonNode nodes = overview.get("nodes");
        assertThat(nodes.get("total").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(nodes.get("ready").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(nodes.get("unreachable").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(nodes.get("total").asLong()).isEqualTo(
                nodes.get("ready").asLong()
                        + nodes.get("suspect").asLong()
                        + nodes.get("unreachable").asLong()
                        + nodes.get("other").asLong()
        );

        JsonNode deployments = overview.get("deployments");
        assertThat(deployments.get("running").asLong())
                .isGreaterThanOrEqualTo(1);
        assertThat(deployments.get("notRunning").asLong())
                .isGreaterThanOrEqualTo(1);
        assertThat(overview.get("projects").asLong()).isGreaterThanOrEqualTo(1);

        // Both deployments keep their reservations.
        JsonNode capacity = find(overview.get("capacity"), "nodeId", nodeId);
        assertThat(capacity.get("status").asText()).isEqualTo("READY");
        assertThat(capacity.get("cpuCapacityMillicores").asInt()).isEqualTo(1500);
        assertThat(capacity.get("cpuReservedMillicores").asLong()).isEqualTo(500);
        assertThat(capacity.get("memoryCapacityMib").asLong()).isEqualTo(1536);
        assertThat(capacity.get("memoryReservedMib").asLong()).isEqualTo(128);

        long startsToday = 0;
        for (JsonNode day : overview.get("commandsPerDay")) {
            if (day.get("day").asText().equals(today.toString())
                    && day.get("type").asText().equals("WORKLOAD_START")) {
                startsToday = day.get("count").asLong();
            }
        }
        assertThat(startsToday).isGreaterThanOrEqualTo(2);

        JsonNode alerts = overview.get("alerts");
        assertThat(find(alerts, "subjectId", lost).get("kind").asText())
                .isEqualTo("NODE_UNREACHABLE");
        assertThat(find(alerts, "subjectId", lost).get("severity").asText())
                .isEqualTo("ERROR");
        JsonNode notRunning = find(alerts, "subjectId", failed);
        assertThat(notRunning.get("kind").asText())
                .isEqualTo("WORKLOAD_NOT_RUNNING");
        assertThat(notRunning.get("subject").asText())
                .isEqualTo(projectName + "/broken");
        assertThat(kinds(alerts)).contains("COMMAND_FAILED");
        assertThat(ids(alerts, "subjectId"))
                .doesNotContain(running.toString());
        assertThat(overview.get("alertsTotal").asInt())
                .isGreaterThanOrEqualTo(alerts.size());

        // Errors come before warnings.
        boolean warningSeen = false;
        for (JsonNode alert : alerts) {
            if (alert.get("severity").asText().equals("WARNING")) {
                warningSeen = true;
            } else {
                assertThat(warningSeen).as("error after a warning").isFalse();
            }
        }
    }

    @Test
    void shouldNotAlertForAStartThatIsStillActive() throws Exception {

        createNode(1000, 1024);
        UUID pending = deployed("web");

        JsonNode overview = read(operator("/api/v1/overview?days=1")
                .andExpect(status().isOk()));
        assertThat(ids(overview.get("alerts"), "subjectId"))
                .doesNotContain(pending.toString());
        assertThat(LocalDate.parse(overview.get("from").asText()))
                .isEqualTo(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    @Test
    void shouldWaitForTheFirstReportAfterASuccessfulStart()
            throws Exception {

        UUID nodeId = createNode(1000, 1024);
        String credential = issueCredential(nodeId);
        UUID started = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        // Only a report of the Agent sets the observed state.
        assertThat(alertIds()).doesNotContain(started.toString());

        // Without a report for longer than the grace, it is one.
        // Every time of the command moves, keeping their order.
        jdbc.update(
                """
                UPDATE commands
                SET created_at = created_at - INTERVAL '3 minutes',
                    updated_at = updated_at - INTERVAL '3 minutes',
                    completed_at = completed_at - INTERVAL '3 minutes',
                    available_at = available_at - INTERVAL '3 minutes',
                    initial_available_at =
                        initial_available_at - INTERVAL '3 minutes',
                    expires_at = expires_at - INTERVAL '3 minutes'
                WHERE workload_id = (
                    SELECT id FROM workloads WHERE deployment_id = ?)
                """,
                started
        );
        assertThat(alertIds()).contains(started.toString());

        // A report of the running container ends it.
        reportRunning(nodeId, credential, started, 1);
        assertThat(alertIds()).doesNotContain(started.toString());
    }

    @Test
    void shouldRefuseInvalidOverviewQueries() throws Exception {

        for (String query : new String[] {"days=0", "days=91"}) {
            operator("/api/v1/overview?" + query)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code")
                            .value("VALIDATION_FAILED"));
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private ResultActions operator(String path) throws Exception {
        return mvc.perform(get(path).header(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + OPERATOR_TOKEN
        ));
    }

    private UUID deployed(String application, int hostPort) throws Exception {
        Map<String, Object> body = deployBody(application);
        body.put("hostPort", hostPort);
        return UUID.fromString(read(
                deploy(UUID.randomUUID(), body)
                        .andExpect(status().isCreated())
        ).get("deploymentId").asText());
    }

    private List<String> alertIds() throws Exception {
        return ids(read(operator("/api/v1/overview")
                .andExpect(status().isOk())).get("alerts"), "subjectId");
    }

    /**
     * The status report of the Agent that sees the container of the
     * deployment running.
     */
    private void reportRunning(
            UUID nodeId,
            String credential,
            UUID deploymentId,
            long sequence
    ) throws Exception {
        Map<String, Object> workload = jdbc.queryForMap(
                "SELECT id, generation FROM workloads WHERE deployment_id = ?",
                deploymentId
        );
        Map<String, Object> observation = new LinkedHashMap<>();
        observation.put("workloadId", workload.get("id"));
        observation.put("generation", workload.get("generation"));
        observation.put("state", "RUNNING");
        observation.put("runtimeId", "a".repeat(64));
        observation.put("exitCode", null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("registrationEpoch", 1);
        body.put("sequence", sequence);
        body.put("observations", List.of(observation));

        mvc.perform(post("/api/v1/agents/{node}/workloads/status", nodeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].outcome")
                        .value("RECORDED"));
    }

    private void sample(UUID nodeId, long sequence, Instant at, double cpu) {
        jdbc.update(
                """
                INSERT INTO node_metrics (
                    node_id, registration_epoch, heartbeat_sequence,
                    cpu_usage_percent, memory_used_mib,
                    memory_capacity_mib, running_workloads,
                    cpu_capacity_millicores, sampled_at, created_at
                )
                VALUES (?, 1, ?, ?, 512, 1536, 2, 1500, ?, ?)
                """,
                nodeId,
                sequence,
                cpu,
                Timestamp.from(at),
                Timestamp.from(at)
        );
    }

    private JsonNode project(String name) throws Exception {
        String after = null;
        for (int page = 0; page < 100; page++) {
            JsonNode found = read(operator(
                    "/api/v1/projects?limit=200"
                            + (after == null ? "" : "&after=" + after)
            ).andExpect(status().isOk()));
            for (JsonNode project : found.get("projects")) {
                if (project.get("name").asText().equals(name)) {
                    return project;
                }
            }
            if (found.get("nextAfter").isNull()) {
                break;
            }
            after = found.get("nextAfter").asText();
        }
        throw new AssertionError("project not listed: " + name);
    }

    private static List<Double> cpu(JsonNode series) {
        List<Double> values = new ArrayList<>();
        series.get("samples").forEach(sample ->
                values.add(sample.get("cpuUsagePercent").asDouble()));
        return values;
    }

    private static List<String> ids(JsonNode items, String field) {
        List<String> values = new ArrayList<>();
        items.forEach(item -> values.add(item.get(field).asText()));
        return values;
    }

    private static List<String> kinds(JsonNode alerts) {
        return ids(alerts, "kind");
    }

    private static JsonNode find(JsonNode items, String field, UUID id) {
        for (JsonNode item : items) {
            if (item.get(field).asText().equals(id.toString())) {
                return item;
            }
        }
        throw new AssertionError(field + " not found: " + id);
    }

    private static JsonNode entry(JsonNode activity, String kind) {
        for (JsonNode entry : activity.get("entries")) {
            if (entry.get("kind").asText().equals(kind)) {
                return entry;
            }
        }
        throw new AssertionError("no " + kind + " entry");
    }
}
