package com.cloudforge.controlplane.command.e2e;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Shared setup of the tests that run the packaged gateway in front of
 * real nginx containers, deployed through the operator API to a
 * packaged Node Agent.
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
abstract class GatewayE2eSupport {

    static final String OPERATOR_TOKEN = new SecretGenerator().generateSecret();

    static final String GATEWAY_TOKEN = new SecretGenerator().generateSecret();

    static final String NODE_LABEL = "com.cloudforge.node-id";

    static final Duration START_TIMEOUT = Duration.ofSeconds(150);

    static final Duration STATE_TIMEOUT = Duration.ofSeconds(60);

    static final Duration GATEWAY_TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    EnrollmentTokenService enrollmentTokens;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper json;

    @LocalServerPort
    int serverPort;

    @TempDir
    Path temporaryDirectory;

    final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    final String fixture = "gateway-e2e-" + UUID.randomUUID();

    final List<AgentProcessHarness> agents = new ArrayList<>();

    final List<GatewayProcessHarness> gateways = new ArrayList<>();

    final List<UUID> tokenIds = new ArrayList<>();

    final List<UUID> nodeIds = new ArrayList<>();

    final List<String> pausedContainers = new ArrayList<>();

    @DynamicPropertySource
    static void configureTokens(DynamicPropertyRegistry registry) {
        registry.add("cloudforge.security.operator.token-hash",
                () -> new SecretHasher().hash(OPERATOR_TOKEN));
        registry.add("cloudforge.security.gateway.token-hash",
                () -> new SecretHasher().hash(GATEWAY_TOKEN));
    }

    @BeforeEach
    void requireTestDatabase() {
        assertEquals("cloudforge_test",
                jdbc.queryForObject("SELECT current_database()", String.class));
    }

    // ========================================================
    // Gateway
    // ========================================================

    GatewayProcessHarness startGateway(Map<String, String> extra) throws Exception {

        Map<String, String> settings = new HashMap<>();
        settings.put("CLOUDFORGE_CONTROL_PLANE_URL", "http://127.0.0.1:" + serverPort);
        settings.put("CLOUDFORGE_GATEWAY_TOKEN", GATEWAY_TOKEN);
        settings.put("CLOUDFORGE_GATEWAY_ROUTE_POLL_MS", "250");
        settings.put("CLOUDFORGE_GATEWAY_HEALTH_INTERVAL_MS", "250");
        settings.put("CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS", "250");
        settings.putAll(extra);

        GatewayProcessHarness gateway = new GatewayProcessHarness(
                GatewayProcessHarness.resolveGatewayJar(), temporaryDirectory, freePort());
        gateways.add(gateway);
        gateway.start(settings);

        return gateway;
    }

    static String healthy(Workload workload) {
        return workload.deploymentId() + " at 127.0.0.1:" + workload.hostPort() + " is HEALTHY";
    }

    static String unhealthy(Workload workload) {
        return workload.deploymentId() + " at 127.0.0.1:" + workload.hostPort() + " is UNHEALTHY";
    }

    static void awaitHealthy(GatewayProcessHarness gateway, Workload workload, int times)
            throws InterruptedException {
        gateway.awaitOutput(healthy(workload), times, GATEWAY_TIMEOUT);
    }

    HttpResponse<String> get(GatewayProcessHarness gateway, String target) throws Exception {
        return http.send(HttpRequest.newBuilder(gateway.uri(target))
                .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    List<Integer> statuses(GatewayProcessHarness gateway, String phase, int count) throws Exception {

        List<Integer> statuses = new ArrayList<>();

        for (int index = 0; index < count; index++) {
            statuses.add(get(gateway, "/apps/" + fixture + "/web/?e2e=" + phase + "-" + index).statusCode());
        }

        return statuses;
    }

    /** Sends one request from a given loopback source address. */
    static int statusFrom(String source, GatewayProcessHarness gateway, String target)
            throws IOException {

        try (Socket socket = new Socket()) {

            socket.bind(new InetSocketAddress(source, 0));
            socket.connect(new InetSocketAddress("127.0.0.1", gateway.port()), 2_000);
            socket.setSoTimeout(10_000);

            OutputStream output = socket.getOutputStream();
            output.write(("GET " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            output.flush();

            InputStream input = socket.getInputStream();
            String statusLine = new String(input.readNBytes(12), StandardCharsets.US_ASCII);

            return Integer.parseInt(statusLine.substring(9, 12));
        }
    }

    // ========================================================
    // Containers
    // ========================================================

    record Workload(UUID deploymentId, UUID workloadId, int hostPort) {

        String container() {
            return "cloudforge-" + workloadId;
        }
    }

    Workload deployRunning(String application) throws Exception {

        int port = freePort();
        JsonNode deployment = deploy(application, port);
        Workload workload = new Workload(
                id(deployment, "deploymentId"), id(deployment, "workloadId"), port);

        awaitDeployment(workload.deploymentId(), START_TIMEOUT,
                operation("WORKLOAD_START", "SUCCEEDED", "RUNNING"));

        return workload;
    }

    void pause(Workload workload) throws Exception {
        docker("container", "pause", workload.container());
        pausedContainers.add(workload.container());
    }

    void unpause(Workload workload) throws Exception {
        docker("container", "unpause", workload.container());
        pausedContainers.remove(workload.container());
    }

    static String accessLog(Workload workload) throws Exception {
        return docker("container", "logs", workload.container());
    }

    static long logged(Workload workload, String text) throws Exception {
        return accessLog(workload).lines().filter(line -> line.contains(text)).count();
    }

    static void awaitLogged(List<Workload> workloads, String text, long expected) throws Exception {

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);

        while (true) {

            long total = 0;

            for (Workload workload : workloads) {
                total += logged(workload, text);
            }

            if (total >= expected) {
                return;
            }

            if (System.nanoTime() > deadline) {
                fail("Backends logged " + total + " of " + expected + " requests with " + text);
            }

            Thread.sleep(100);
        }
    }

    // ========================================================
    // Agents
    // ========================================================

    UUID enroll(String name) throws Exception {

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
    // Control Plane APIs
    // ========================================================

    JsonNode routes() throws Exception {

        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + serverPort + "/api/v1/gateway/routes"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + GATEWAY_TOKEN)
                .GET());

        assertEquals(200, response.statusCode(), response.body());

        return json.readTree(response.body());
    }

    JsonNode routeOf(JsonNode routes, String application) {

        for (JsonNode route : routes.get("routes")) {
            if (fixture.equals(route.get("project").asText())
                    && application.equals(route.get("application").asText())) {
                return route;
            }
        }

        return fail("No route for " + application + ": " + routes);
    }

    JsonNode deploy(String application, int hostPort) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("project", fixture);
        body.put("application", application);
        body.put("image", "nginx:alpine");
        body.put("cpuMillicores", 250);
        body.put("memoryMib", 64);
        body.put("hostPort", hostPort);
        body.put("containerPort", 80);

        HttpResponse<String> response = send(operatorRequest("")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))));

        assertEquals(201, response.statusCode(), response.body());

        return json.readTree(response.body());
    }

    void operate(String operation, UUID deploymentId) throws Exception {

        HttpResponse<String> response = send(operatorRequest("/" + deploymentId + "/" + operation)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertEquals(202, response.statusCode(), response.body());
    }

    JsonNode deployment(UUID deploymentId) throws Exception {

        HttpResponse<String> response = send(operatorRequest("/" + deploymentId).GET());

        assertEquals(200, response.statusCode(), response.body());

        return json.readTree(response.body());
    }

    JsonNode awaitDeployment(UUID deploymentId, Duration timeout, Predicate<JsonNode> condition)
            throws Exception {

        long deadline = System.nanoTime() + timeout.toNanos();
        JsonNode current = deployment(deploymentId);

        while (!condition.test(current)) {

            if (System.nanoTime() >= deadline) {
                fail("Deployment did not reach the expected state: " + current);
            }

            Thread.sleep(250);
            current = deployment(deploymentId);
        }

        return current;
    }

    static Predicate<JsonNode> operation(String type, String status, String observedState) {
        return body -> {
            JsonNode operation = body.path("lastOperation");

            if ("FAILED".equals(operation.path("status").asText())) {
                fail("Workload command failed: " + body);
            }

            return type.equals(operation.path("type").asText())
                    && status.equals(operation.path("status").asText())
                    && observedState.equals(body.path("observedState").asText());
        };
    }

    HttpRequest.Builder operatorRequest(String path) {
        return HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + serverPort + "/api/v1/deployments" + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + OPERATOR_TOKEN);
    }

    HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    // ========================================================
    // Database
    // ========================================================

    UUID nodeIdOf(String nodeName) {
        return jdbc.query(
                "SELECT id FROM nodes WHERE node_name = ?",
                (row, index) -> row.getObject("id", UUID.class),
                nodeName
        ).stream().findFirst().orElse(null);
    }

    NodeStatus nodeStatus(UUID nodeId) {
        return NodeStatus.valueOf(jdbc.queryForObject(
                "SELECT status FROM nodes WHERE id = ?", String.class, nodeId));
    }

    boolean reconciliationRequired(UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT reconciliation_required FROM nodes WHERE id = ?", Boolean.class, nodeId);
    }

    // ========================================================
    // Helpers
    // ========================================================

    static UUID id(JsonNode body, String field) {
        return UUID.fromString(body.get(field).asText());
    }

    static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    static List<String> containersOf(UUID nodeId) throws Exception {
        return docker(
                "container", "ls", "--all", "--quiet", "--no-trunc",
                "--filter", "label=" + NODE_LABEL + "=" + nodeId
        ).lines().filter(line -> !line.isBlank()).toList();
    }

    static <T> List<T> runConcurrently(List<Callable<T>> calls) throws Exception {

        CyclicBarrier barrier = new CyclicBarrier(calls.size());
        List<Future<T>> futures = new ArrayList<>();
        List<T> results = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(calls.size())) {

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

    static String docker(String... arguments) throws IOException, InterruptedException {

        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(List.of(arguments));

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Docker command did not finish");
        assertEquals(0, process.exitValue(), output);

        return output;
    }

    // ========================================================
    // Cleanup
    // ========================================================

    @AfterEach
    void removeFixtures() throws Exception {

        for (GatewayProcessHarness gateway : gateways) {
            gateway.close();
        }

        for (GatewayProcessHarness gateway : gateways) {
            assertFalse(gateway.isAlive(), "Gateway is still running");
        }

        // Agents first, so that nothing changes while cleaning.
        for (AgentProcessHarness agent : agents) {
            agent.close();
        }

        for (AgentProcessHarness agent : agents) {
            assertFalse(agent.isAlive(), "Agent is still running");
        }

        for (String container : List.copyOf(pausedContainers)) {
            docker("container", "unpause", container);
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
            jdbc.update("DELETE FROM resource_reservations WHERE node_id = ?", nodeId);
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
            jdbc.update("DELETE FROM enrollment_tokens WHERE id = ?", tokenId);
        }

        for (UUID nodeId : nodeIds) {
            jdbc.update("DELETE FROM node_credentials WHERE node_id = ?", nodeId);
            jdbc.update("DELETE FROM node_metrics WHERE node_id = ?", nodeId);
            jdbc.update("DELETE FROM nodes WHERE id = ? AND node_name LIKE ?", nodeId, fixture + "-%");
        }
    }
}
