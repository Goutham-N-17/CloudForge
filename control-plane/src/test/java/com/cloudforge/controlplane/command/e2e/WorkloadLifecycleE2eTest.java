package com.cloudforge.controlplane.command.e2e;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Deploys real nginx containers through the operator API to
 * packaged Node Agents that run as separate processes and use
 * the Docker engine of the host.
 *
 * Every container, node and database row that a test creates is
 * removed after it. Other containers are never touched.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "server.address=127.0.0.1",
                "spring.datasource.url="
                        + "jdbc:postgresql://127.0.0.1:5433/cloudforge_test",
                "spring.flyway.clean-disabled=true",
                "cloudforge.command.recovery.enabled=true",
                "cloudforge.command.recovery.interval-ms=250",
                "cloudforge.command.recovery.initial-delay-ms=250",
                "cloudforge.node.heartbeat-interval-seconds=2",
                "cloudforge.node.suspect-timeout-seconds=8",
                "cloudforge.node.unreachable-timeout-seconds=12",
                "cloudforge.node.health-monitor.enabled=true",
                "cloudforge.node.health-monitor.interval-ms=1000",
                "cloudforge.node.health-monitor.initial-delay-ms=500"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "cloudforge.e2e.enabled", matches = "true")
@Timeout(value = 240, unit = TimeUnit.SECONDS)
class WorkloadLifecycleE2eTest {

    private static final String OPERATOR_TOKEN =
            new SecretGenerator().generateSecret();

    private static final String NODE_LABEL = "com.cloudforge.node-id";

    private static final Duration START_TIMEOUT = Duration.ofSeconds(150);

    private static final Duration STATE_TIMEOUT = Duration.ofSeconds(60);

    @Autowired
    private EnrollmentTokenService enrollmentTokens;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @LocalServerPort
    private int serverPort;

    @TempDir
    Path temporaryDirectory;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    private final String fixture = "workload-e2e-" + UUID.randomUUID();

    private final List<AgentProcessHarness> agents = new ArrayList<>();

    private final List<UUID> tokenIds = new ArrayList<>();

    private final List<UUID> nodeIds = new ArrayList<>();

    @DynamicPropertySource
    static void configureOperatorToken(DynamicPropertyRegistry registry) {
        registry.add(
                "cloudforge.security.operator.token-hash",
                () -> new SecretHasher().hash(OPERATOR_TOKEN)
        );
    }

    @BeforeEach
    void requireTestDatabase() {
        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject("SELECT current_database()", String.class)
        );
    }

    // ========================================================
    // A. One node
    // ========================================================

    @Test
    void shouldServeRestartAndStopRealContainer() throws Exception {

        UUID nodeId = enroll("a");
        int port = freePort();

        JsonNode deployment = deploy("web", port);
        UUID deploymentId = id(deployment, "deploymentId");
        UUID workloadId = id(deployment, "workloadId");

        assertEquals(nodeId, id(deployment, "nodeId"));

        awaitDeployment(deploymentId, START_TIMEOUT,
                operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));
        await(() -> httpStatus(port) == 200, STATE_TIMEOUT);

        assertEquals(nodeId.toString(), docker(
                "container", "inspect", "--format",
                "{{index .Config.Labels \"" + NODE_LABEL + "\"}}",
                containerName(workloadId)
        ).strip());

        operate("restart", deploymentId);
        awaitDeployment(deploymentId, STATE_TIMEOUT,
                operation("WORKLOAD_RESTART", "SUCCEEDED", "RUNNING"));
        await(() -> httpStatus(port) == 200, STATE_TIMEOUT);

        operate("stop", deploymentId);
        JsonNode stopped = awaitDeployment(deploymentId, STATE_TIMEOUT,
                operation("WORKLOAD_STOP", "SUCCEEDED", "EXITED"));

        assertEquals("STOPPED", stopped.get("desiredState").asText());
        assertEquals(0L, activeReservations(workloadId));
        assertEquals(-1, httpStatus(port));
    }

    @Test
    void shouldRecordContainerRemovedOutsideCloudForge() throws Exception {

        enroll("a");

        JsonNode deployment = deploy("web", null);
        UUID deploymentId = id(deployment, "deploymentId");
        UUID workloadId = id(deployment, "workloadId");

        awaitDeployment(deploymentId, START_TIMEOUT,
                operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));

        docker("container", "rm", "--force", containerName(workloadId));

        // The next status report notices the absence.
        JsonNode absent = awaitDeployment(deploymentId, STATE_TIMEOUT,
                body -> "ABSENT".equals(body.path("observedState").asText()));

        assertEquals("RUNNING", absent.get("desiredState").asText());
        assertEquals(1L, activeReservations(workloadId));
    }

    // ========================================================
    // B. Two nodes on one Docker engine
    // ========================================================

    @Test
    void shouldPlaceDeploymentsOnBothNodes() throws Exception {

        UUID first = enroll("a");
        UUID second = enroll("b");

        JsonNode one = deploy("one", null);
        JsonNode two = deploy("two", null);

        // The first deployment leaves its node with less free
        // capacity, so the second one goes to the other node.
        assertEquals(
                Set.of(first, second),
                Set.of(id(one, "nodeId"), id(two, "nodeId"))
        );

        for (JsonNode deployment : List.of(one, two)) {

            awaitDeployment(id(deployment, "deploymentId"), START_TIMEOUT,
                    operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));

            assertEquals(id(deployment, "nodeId").toString(), docker(
                    "container", "inspect", "--format",
                    "{{index .Config.Labels \"" + NODE_LABEL + "\"}}",
                    containerName(id(deployment, "workloadId"))
            ).strip());
        }

        // Each Agent counts only the containers of its own node.
        for (UUID nodeId : List.of(first, second)) {
            assertFalse(reconciliationRequired(nodeId));
        }
    }

    // ========================================================
    // C. Recovery
    // ========================================================

    @Test
    void shouldReconcileNodeAfterItWasUnreachable() throws Exception {

        UUID nodeId = enroll("a");

        JsonNode deployment = deploy("web", null);
        UUID deploymentId = id(deployment, "deploymentId");

        awaitDeployment(deploymentId, START_TIMEOUT,
                operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));

        // The container keeps running without its Agent.
        AgentProcessHarness stopped = agents.get(0);
        stopped.stopGracefully();

        await(() -> nodeStatus(nodeId) == NodeStatus.UNREACHABLE,
                STATE_TIMEOUT);
        assertTrue(reconciliationRequired(nodeId));

        AgentProcessHarness restarted = stopped.forRestart();
        agents.add(restarted);
        restarted.start(null);

        await(() -> nodeStatus(nodeId) == NodeStatus.READY
                        && !reconciliationRequired(nodeId),
                STATE_TIMEOUT);

        // The Agent logs the inventory answer after PostgreSQL
        // already shows the reconciled node.
        restarted.awaitOutput("reconciliationRequired=false; matching=1",
                Duration.ofSeconds(10));
        assertTrue(restarted.outputContains("Workload inventory accepted"));
        assertEquals("RUNNING",
                deployment(deploymentId).get("observedState").asText());

        // The reconciled node accepts new workloads again.
        JsonNode next = deploy("next", null);

        assertEquals(nodeId, id(next, "nodeId"));
        awaitDeployment(id(next, "deploymentId"), START_TIMEOUT,
                operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));
    }

    // ========================================================
    // D. Safety
    // ========================================================

    @Test
    void shouldRefuseUnsafeAndUnauthorizedRequests() throws Exception {

        UUID nodeId = enroll("a");

        // Without the operator token nothing is stored.
        for (String token : new String[] {null, "wrong-" + OPERATOR_TOKEN}) {
            assertEquals(401, requestDeployment(
                    body("web", null, 250), UUID.randomUUID(), token)
                    .statusCode());
        }
        assertEquals(0L, count(
                "SELECT COUNT(*) FROM projects WHERE name = ?", fixture));

        // The registered capacity minus the headroom is less.
        int cpuCapacity = jdbc.queryForObject(
                "SELECT cpu_capacity_millicores FROM nodes WHERE id = ?",
                Integer.class,
                nodeId
        );
        HttpResponse<String> tooLarge = requestDeployment(
                body("large", null, cpuCapacity),
                UUID.randomUUID(),
                OPERATOR_TOKEN
        );

        assertEquals(409, tooLarge.statusCode());
        assertEquals("NO_SUITABLE_NODE",
                json.readTree(tooLarge.body()).get("code").asText());

        // A repeated request returns the same deployment.
        UUID key = UUID.randomUUID();
        Map<String, Object> repeated = body("repeated", null, 250);
        HttpResponse<String> first =
                requestDeployment(repeated, key, OPERATOR_TOKEN);
        HttpResponse<String> second =
                requestDeployment(repeated, key, OPERATOR_TOKEN);

        assertEquals(201, first.statusCode(), first.body());
        assertEquals(200, second.statusCode(), second.body());
        assertEquals(
                id(json.readTree(first.body()), "deploymentId"),
                id(json.readTree(second.body()), "deploymentId")
        );

        // Four applications ask for one host port at the same time.
        int port = freePort();
        List<Callable<Integer>> calls = new ArrayList<>();

        for (int index = 0; index < 4; index++) {
            Map<String, Object> request = body("port-" + index, port, 250);
            calls.add(() -> requestDeployment(
                    request, UUID.randomUUID(), OPERATOR_TOKEN)
                    .statusCode());
        }

        assertEquals(
                List.of(201, 409, 409, 409),
                runConcurrently(calls).stream().sorted().toList()
        );

        // One container for each accepted deployment.
        for (JsonNode deployment : deploymentsOfFixture()) {
            awaitDeployment(id(deployment, "deploymentId"), START_TIMEOUT,
                    operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));
        }

        assertEquals(2, containersOf(nodeId).size());
        assertEquals(2L, count(
                """
                SELECT COUNT(*)
                FROM resource_reservations
                WHERE node_id = ? AND status = 'ACTIVE'
                """,
                nodeId
        ));
        await(() -> httpStatus(port) == 200, STATE_TIMEOUT);
    }

    // ========================================================
    // Agents
    // ========================================================

    /**
     * Enrolls a packaged Agent and waits until its node is ready
     * and reconciled by the first inventory.
     */
    private UUID enroll(String name) throws Exception {

        String nodeName = fixture + "-" + name;

        AgentProcessHarness agent = new AgentProcessHarness(
                AgentProcessHarness.resolveAgentJar(),
                temporaryDirectory,
                URI.create("http://127.0.0.1:" + serverPort),
                nodeName
        );
        agents.add(agent);

        var issued = enrollmentTokens.issueToken(nodeName, null);
        tokenIds.add(issued.tokenId());

        agent.start(issued.rawToken());

        agent.await(() -> nodeIdOf(nodeName) != null, STATE_TIMEOUT);

        UUID nodeId = nodeIdOf(nodeName);
        nodeIds.add(nodeId);

        agent.await(
                () -> nodeStatus(nodeId) == NodeStatus.READY
                        && !reconciliationRequired(nodeId),
                STATE_TIMEOUT
        );

        return nodeId;
    }

    // ========================================================
    // Operator API
    // ========================================================

    private JsonNode deploy(String application, Integer hostPort)
            throws Exception {

        HttpResponse<String> response = requestDeployment(
                body(application, hostPort, 250),
                UUID.randomUUID(),
                OPERATOR_TOKEN
        );

        assertEquals(201, response.statusCode(), response.body());

        return json.readTree(response.body());
    }

    private Map<String, Object> body(
            String application,
            Integer hostPort,
            int cpuMillicores
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("project", fixture);
        body.put("application", application);
        body.put("image", "nginx:alpine");
        body.put("cpuMillicores", cpuMillicores);
        body.put("memoryMib", 64);
        body.put("hostPort", hostPort);
        body.put("containerPort", hostPort == null ? null : 80);
        return body;
    }

    private HttpResponse<String> requestDeployment(
            Map<String, Object> body,
            UUID idempotencyKey,
            String token
    ) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + serverPort
                                + "/api/v1/deployments"))
                .timeout(Duration.ofSeconds(10))
                .header("Idempotency-Key", idempotencyKey.toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(
                        json.writeValueAsBytes(body)));

        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }

        return send(request);
    }

    private List<JsonNode> deploymentsOfFixture() throws Exception {

        List<JsonNode> found = new ArrayList<>();

        for (UUID deploymentId : jdbc.queryForList(
                """
                SELECT d.id
                FROM deployments d
                JOIN releases r ON r.id = d.release_id
                JOIN applications a ON a.id = r.application_id
                JOIN projects p ON p.id = a.project_id
                WHERE p.name = ?
                """,
                UUID.class,
                fixture
        )) {
            found.add(deployment(deploymentId));
        }

        return found;
    }

    private void operate(String operation, UUID deploymentId)
            throws Exception {

        HttpResponse<String> response = send(
                operatorRequest("/" + deploymentId + "/" + operation)
                        .header("Idempotency-Key",
                                UUID.randomUUID().toString())
                        .POST(HttpRequest.BodyPublishers.noBody()));

        assertEquals(202, response.statusCode(), response.body());
    }

    private JsonNode deployment(UUID deploymentId) throws Exception {

        HttpResponse<String> response = send(
                operatorRequest("/" + deploymentId).GET());

        assertEquals(200, response.statusCode(), response.body());

        return json.readTree(response.body());
    }

    private JsonNode awaitDeployment(
            UUID deploymentId,
            Duration timeout,
            Predicate<JsonNode> condition
    ) throws Exception {

        long deadline = System.nanoTime() + timeout.toNanos();
        JsonNode current = deployment(deploymentId);

        while (!condition.test(current)) {

            if (System.nanoTime() >= deadline) {
                fail("Deployment did not reach the expected state: "
                        + current);
            }

            Thread.sleep(250);
            current = deployment(deploymentId);
        }

        return current;
    }

    private static Predicate<JsonNode> operation(
            String type,
            String status,
            String observedState
    ) {
        return body -> {
            JsonNode operation = body.path("lastOperation");

            if ("FAILED".equals(operation.path("status").asText())) {
                fail("Workload command failed: " + body);
            }

            return type.equals(operation.path("type").asText())
                    && status.equals(operation.path("status").asText())
                    && observedState.equals(
                            body.path("observedState").asText());
        };
    }

    private HttpRequest.Builder operatorRequest(String path) {
        return HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + serverPort
                                + "/api/v1/deployments" + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + OPERATOR_TOKEN);
    }

    private HttpResponse<String> send(HttpRequest.Builder request)
            throws IOException, InterruptedException {
        return http.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        );
    }

    /**
     * Returns the HTTP status of the published container port,
     * or -1 if nothing answers.
     */
    private int httpStatus(int port) {
        try {
            return http.send(
                    HttpRequest.newBuilder(URI.create(
                                    "http://127.0.0.1:" + port + "/"))
                            .timeout(Duration.ofSeconds(2))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.discarding()
            ).statusCode();
        } catch (IOException exception) {
            return -1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    // ========================================================
    // Database
    // ========================================================

    private UUID nodeIdOf(String nodeName) {
        return jdbc.query(
                "SELECT id FROM nodes WHERE node_name = ?",
                (row, index) -> row.getObject("id", UUID.class),
                nodeName
        ).stream().findFirst().orElse(null);
    }

    private NodeStatus nodeStatus(UUID nodeId) {
        return NodeStatus.valueOf(jdbc.queryForObject(
                "SELECT status FROM nodes WHERE id = ?",
                String.class,
                nodeId
        ));
    }

    private boolean reconciliationRequired(UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT reconciliation_required FROM nodes WHERE id = ?",
                Boolean.class,
                nodeId
        );
    }

    private long count(String query, Object... arguments) {
        return jdbc.queryForObject(query, Long.class, arguments);
    }

    private long activeReservations(UUID workloadId) {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM resource_reservations
                WHERE workload_id = ? AND status = 'ACTIVE'
                """,
                Long.class,
                workloadId
        );
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static UUID id(JsonNode body, String field) {
        return UUID.fromString(body.get(field).asText());
    }

    private static String containerName(UUID workloadId) {
        return "cloudforge-" + workloadId;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(
                0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static void await(BooleanSupplier condition, Duration timeout)
            throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (!condition.getAsBoolean()) {

            if (System.nanoTime() >= deadline) {
                fail("Condition not reached within " + timeout);
            }

            Thread.sleep(250);
        }
    }

    private static List<String> containersOf(UUID nodeId)
            throws IOException, InterruptedException {

        return docker(
                "container", "ls", "--all", "--quiet", "--no-trunc",
                "--filter", "label=" + NODE_LABEL + "=" + nodeId
        ).lines().filter(line -> !line.isBlank()).toList();
    }

    /**
     * Runs all calls at the same time and returns their results.
     */
    private static <T> List<T> runConcurrently(List<Callable<T>> calls)
            throws Exception {

        CyclicBarrier barrier = new CyclicBarrier(calls.size());
        List<Future<T>> futures = new ArrayList<>();
        List<T> results = new ArrayList<>();

        try (ExecutorService executor =
                Executors.newFixedThreadPool(calls.size())) {

            for (Callable<T> call : calls) {
                futures.add(executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return call.call();
                }));
            }

            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
        }

        return results;
    }

    private static String docker(String... arguments)
            throws IOException, InterruptedException {

        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(List.of(arguments));

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();

        String output = new String(
                process.getInputStream().readAllBytes(),
                StandardCharsets.UTF_8
        );

        assertTrue(process.waitFor(60, TimeUnit.SECONDS),
                "Docker command did not finish");
        assertEquals(0, process.exitValue(), output);

        return output;
    }

    // ========================================================
    // Cleanup
    // ========================================================

    @AfterEach
    void removeFixtures() throws Exception {

        // Agents first, so that nothing changes while cleaning.
        for (AgentProcessHarness agent : agents) {
            agent.close();
        }

        for (AgentProcessHarness agent : agents) {
            assertFalse(agent.isAlive(), "Agent is still running");
        }

        // Only containers labelled with a node of this test.
        for (UUID nodeId : nodeIds) {
            for (String container : containersOf(nodeId)) {
                docker("container", "rm", "--force", container);
            }
        }

        for (UUID nodeId : nodeIds) {
            jdbc.update("""
                    DELETE FROM command_attempts
                    WHERE command_id IN (
                        SELECT id FROM commands WHERE node_id = ?
                    )
                    """, nodeId);
            jdbc.update("DELETE FROM commands WHERE node_id = ?", nodeId);
            jdbc.update(
                    "DELETE FROM resource_reservations WHERE node_id = ?",
                    nodeId
            );
            jdbc.update("""
                    DELETE FROM workload_events
                    WHERE workload_id IN (
                        SELECT id FROM workloads WHERE node_id = ?
                    )
                    """, nodeId);
            jdbc.update("DELETE FROM workloads WHERE node_id = ?", nodeId);
        }

        jdbc.update("""
                DELETE FROM deployments
                WHERE release_id IN (
                    SELECT r.id
                    FROM releases r
                    JOIN applications a ON a.id = r.application_id
                    JOIN projects p ON p.id = a.project_id
                    WHERE p.name = ?
                )
                """, fixture);
        jdbc.update("""
                DELETE FROM releases
                WHERE application_id IN (
                    SELECT a.id
                    FROM applications a
                    JOIN projects p ON p.id = a.project_id
                    WHERE p.name = ?
                )
                """, fixture);
        jdbc.update("""
                DELETE FROM applications
                WHERE project_id IN (
                    SELECT id FROM projects WHERE name = ?
                )
                """, fixture);
        jdbc.update("DELETE FROM projects WHERE name = ?", fixture);

        for (UUID tokenId : tokenIds) {
            jdbc.update(
                    "DELETE FROM enrollment_tokens WHERE id = ?",
                    tokenId
            );
        }

        for (UUID nodeId : nodeIds) {
            jdbc.update(
                    "DELETE FROM node_credentials WHERE node_id = ?",
                    nodeId
            );
            jdbc.update(
                    "DELETE FROM node_metrics WHERE node_id = ?",
                    nodeId
            );
            jdbc.update(
                    "DELETE FROM nodes WHERE id = ? AND node_name LIKE ?",
                    nodeId,
                    fixture + "-%"
            );
        }
    }
}
