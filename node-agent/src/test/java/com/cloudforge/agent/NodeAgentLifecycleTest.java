package com.cloudforge.agent;

import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.identity.CredentialStore;
import com.cloudforge.agent.identity.HeartbeatSequenceStore;
import com.cloudforge.agent.json.AgentJson;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class NodeAgentLifecycleTest {

        private static final UUID NODE_ID = UUID.fromString(
                        "550e8400-e29b-41d4-a716-446655440000");

        private static final String CREDENTIAL = "A".repeat(43);

        private static final Instant NOW = Instant.parse("2026-12-08T04:00:00Z");

        @TempDir
        Path temporaryDirectory;

        private Path agentHome;

        private HttpServer server;

        private URI controlPlaneUrl;

        private AgentIdentity identity;

        private final AtomicInteger heartbeatCalls = new AtomicInteger();

        private final AtomicInteger commandClaimCalls = new AtomicInteger();

        private final AtomicInteger responseStatus = new AtomicInteger(200);

        private final List<Long> receivedSequences = new CopyOnWriteArrayList<>();

        private final List<Long> inventorySequences = new CopyOnWriteArrayList<>();

        private final List<String> receivedCredentials = new CopyOnWriteArrayList<>();

        private final List<Process> processes = new ArrayList<>();

        @BeforeEach
        void setUp() throws Exception {

                Files.setPosixFilePermissions(
                                temporaryDirectory,
                                PosixFilePermissions.fromString("rwx------"));

                agentHome = temporaryDirectory.resolve("agent");

                server = HttpServer.create(
                                new InetSocketAddress("127.0.0.1", 0),
                                0);

                server.createContext(
                                "/api/v1/agents/" + NODE_ID + "/heartbeat",
                                this::handleHeartbeat);

                server.createContext(
                                "/api/v1/agents/" + NODE_ID + "/commands/claim",
                                this::handleCommandClaim);

                server.createContext(
                                "/api/v1/agents/" + NODE_ID + "/workloads/inventory",
                                this::handleInventory);

                server.start();

                controlPlaneUrl = URI.create(
                                "http://127.0.0.1:"
                                                + server.getAddress().getPort());

                identity = new AgentIdentity(
                                1,
                                controlPlaneUrl,
                                NODE_ID,
                                "test-node",
                                1,
                                CREDENTIAL,
                                1,
                                NOW);

                try (
                                var lock = AgentInstanceLock.acquire(agentHome)) {

                        new CredentialStore(lock)
                                        .saveNew(identity);
                }
        }

        @AfterEach
        void tearDown() throws Exception {

                for (Process process : processes) {

                        if (process.isAlive()) {

                                process.destroy();

                                if (!process.waitFor(
                                                20, TimeUnit.SECONDS)) {

                                        process.destroyForcibly();

                                        process.waitFor(
                                                        5, TimeUnit.SECONDS);
                                }
                        }

                        process.getInputStream().close();
                        process.getErrorStream().close();
                        process.getOutputStream().close();
                }

                if (server != null) {

                        server.stop(0);
                }
        }

        private void handleHeartbeat(
                        HttpExchange exchange) throws IOException {

                try {

                        String body = new String(
                                        exchange.getRequestBody().readAllBytes(),
                                        StandardCharsets.UTF_8);

                        var json = AgentJson.createMapper()
                                        .readTree(body);

                        long sequence = json.get("sequence").asLong();

                        String authorization = exchange.getRequestHeaders()
                                        .getFirst("Authorization");

                        receivedCredentials.add(
                                        authorization == null
                                                        ? "MISSING"
                                                        : authorization);

                        receivedSequences.add(sequence);

                        int status = responseStatus.get();

                        String response;

                        if (status == 200) {

                                response = """
                                                {
                                                  "nodeId": "%s",
                                                  "registrationEpoch": 1,
                                                  "acceptedSequence": %d,
                                                  "status": "READY",
                                                  "reconciliationRequired": true,
                                                  "heartbeatIntervalSeconds": 1,
                                                  "serverTime": "%s"
                                                }
                                                """.formatted(
                                                NODE_ID,
                                                sequence,
                                                Instant.now());

                        } else {

                                response = "{}";
                        }

                        byte[] bytes = response.getBytes(
                                        StandardCharsets.UTF_8);

                        exchange.getResponseHeaders().set(
                                        "Content-Type",
                                        "application/json");

                        exchange.sendResponseHeaders(
                                        status,
                                        bytes.length);

                        exchange.getResponseBody().write(bytes);

                        heartbeatCalls.incrementAndGet();

                } finally {

                        exchange.close();
                }
        }

        private void handleCommandClaim(
                        HttpExchange exchange) throws IOException {

                try {

                        if (!"POST".equals(
                                        exchange.getRequestMethod())) {

                                exchange.sendResponseHeaders(
                                                405,
                                                -1);

                                return;
                        }

                        String authorization = exchange.getRequestHeaders()
                                        .getFirst("Authorization");

                        if (!("Bearer " + CREDENTIAL)
                                        .equals(authorization)) {

                                exchange.sendResponseHeaders(
                                                401,
                                                -1);

                                return;
                        }

                        String body = new String(

                                        exchange.getRequestBody()
                                                        .readAllBytes(),

                                        StandardCharsets.UTF_8);

                        var json = AgentJson.createMapper()
                                        .readTree(body);

                        if (json == null

                                        || !json.isObject()

                                        || json.size() != 1

                                        || !json.has("registrationEpoch")

                                        || !json.get("registrationEpoch")
                                                        .isIntegralNumber()

                                        || !json.get("registrationEpoch")
                                                        .canConvertToLong()

                                        || json.get("registrationEpoch")
                                                        .longValue() != 1L) {

                                exchange.sendResponseHeaders(
                                                400,
                                                -1);

                                return;
                        }

                        // Record a valid authenticated claim request.

                        commandClaimCalls.incrementAndGet();

                        // Simulate an empty command queue.

                        exchange.getResponseHeaders().set(
                                        "Cache-Control",
                                        "no-store");

                        exchange.sendResponseHeaders(
                                        204,
                                        -1);

                } finally {

                        exchange.close();
                }
        }

        /**
         * Accepts the workload inventory that the Agent sends after
         * its first heartbeat when Docker is available.
         */
        private void handleInventory(
                        HttpExchange exchange) throws IOException {

                try {

                        long sequence = AgentJson.createMapper()
                                        .readTree(exchange.getRequestBody()
                                                        .readAllBytes())
                                        .get("sequence")
                                        .asLong();

                        inventorySequences.add(sequence);

                        byte[] bytes = """
                                        {
                                          "nodeId": "%s",
                                          "registrationEpoch": 1,
                                          "acceptedSequence": %d,
                                          "reconciliationRequired": false,
                                          "matching": 0,
                                          "missing": 0,
                                          "mismatched": 0,
                                          "uncertain": 0,
                                          "unexpected": 0,
                                          "untracked": 0,
                                          "resolvedCommands": 0
                                        }
                                        """.formatted(NODE_ID, sequence)
                                        .getBytes(StandardCharsets.UTF_8);

                        exchange.getResponseHeaders().set(
                                        "Content-Type",
                                        "application/json");

                        exchange.sendResponseHeaders(
                                        200,
                                        bytes.length);

                        exchange.getResponseBody().write(bytes);

                } finally {

                        exchange.close();
                }
        }

        private void initializeSequence()
                        throws IOException {

                try (
                                var lock = AgentInstanceLock.acquire(agentHome)) {

                        new HeartbeatSequenceStore(lock)
                                        .initializeNew(identity);
                }
        }

        private long persistedSequence()
                        throws IOException {

                try (
                                var lock = AgentInstanceLock.acquire(agentHome)) {

                        return new HeartbeatSequenceStore(lock)
                                        .load(identity)
                                        .lastReservedSequence();
                }
        }

        private Process startAgent(String... arguments)
                        throws IOException {

                String javaExecutable = Path.of(
                                System.getProperty("java.home"),
                                "bin",
                                "java").toString();

                List<String> command = new ArrayList<>();

                command.add(javaExecutable);
                command.add("-cp");
                command.add(System.getProperty("java.class.path"));
                command.add(NodeAgentApplication.class.getName());

                command.addAll(List.of(arguments));

                ProcessBuilder builder = new ProcessBuilder(command);

                var environment = builder.environment();

                environment.keySet().removeIf(
                                key -> key.startsWith("CLOUDFORGE_"));

                environment.put(
                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                controlPlaneUrl.toString());

                environment.put(
                                "CLOUDFORGE_AGENT_HOME",
                                agentHome.toString());

                builder.redirectErrorStream(true);

                Process process = builder.start();

                processes.add(process);

                return process;
        }

        private void await(
                        BooleanSupplier condition) throws InterruptedException {

                long deadline = System.nanoTime()
                                + TimeUnit.SECONDS.toNanos(25);

                while (!condition.getAsBoolean()) {

                        if (System.nanoTime() >= deadline) {

                                fail("Timed out waiting for Agent lifecycle event");
                        }

                        Thread.sleep(50);
                }
        }

        private String readOutput(Process process)
                        throws IOException {

                return new String(
                                process.getInputStream().readAllBytes(),
                                StandardCharsets.UTF_8);
        }

        private void stopAgent(Process process)
                        throws Exception {

                // Send SIGTERM without closing the output pipe.

                Process signal = new ProcessBuilder(
                                "kill",
                                "-TERM",
                                Long.toString(process.pid())).start();

                assertTrue(
                                signal.waitFor(5, TimeUnit.SECONDS));

                assertEquals(0, signal.exitValue());

                assertTrue(
                                process.waitFor(20, TimeUnit.SECONDS),
                                "Agent did not stop gracefully");

                assertFalse(process.isAlive());
        }

        @Test
        void shouldRunContinuouslyAndAuthenticate()
                        throws Exception {

                initializeSequence();

                Process process = startAgent();

                await(() -> heartbeatCalls.get() >= 3);

                await(() -> commandClaimCalls.get() >= 1);

                assertTrue(
                                commandClaimCalls.get() >= 1,
                                "Agent must poll commands after initial readiness");

                assertTrue(process.isAlive());

                // Workload inventories use the same sequence, so
                // heartbeat sequences may have gaps.
                List<Long> received = List.copyOf(receivedSequences);

                List<Long> heartbeats = received.subList(0, 3);

                assertEquals(1L, heartbeats.get(0));

                assertTrue(
                                heartbeats.get(0) < heartbeats.get(1)
                                                && heartbeats.get(1) < heartbeats.get(2));

                Set<Long> used = new HashSet<>(received);

                for (long sequence : inventorySequences) {

                        assertTrue(
                                        used.add(sequence),
                                        "Sequence used twice: " + sequence);
                }

                for (String authorization : receivedCredentials) {

                        assertEquals(
                                        "Bearer " + CREDENTIAL,
                                        authorization);
                }

                stopAgent(process);
        }

        @Test
        void shouldReleaseInstanceLockOnShutdown()
                        throws Exception {

                initializeSequence();

                Process process = startAgent();

                await(() -> heartbeatCalls.get() >= 1);

                assertThrows(
                                IOException.class,
                                () -> {

                                        try (
                                                        var ignored = AgentInstanceLock.acquire(
                                                                        agentHome)) {

                                                // A second process must not own the lock.
                                        }
                                });

                stopAgent(process);

                try (
                                var lock = AgentInstanceLock.acquire(agentHome)) {

                        assertTrue(lock.isHeld());
                }

                String output = readOutput(process);

                assertTrue(
                                output.contains("Heartbeat loop stopped"));

                assertFalse(
                                output.contains("Terminal workload inventory failure"));

                assertFalse(output.contains(CREDENTIAL));
        }

        @Test
        void shouldResumeSequenceAfterProcessRestart()
                        throws Exception {

                initializeSequence();

                Process first = startAgent();

                await(() -> heartbeatCalls.get() >= 2);

                stopAgent(first);

                long lastReserved = persistedSequence();

                int previousCalls = heartbeatCalls.get();

                int previousReceived = receivedSequences.size();

                Process second = startAgent();

                await(
                                () -> heartbeatCalls.get() > previousCalls);

                assertEquals(
                                lastReserved + 1,
                                receivedSequences.get(previousReceived));

                stopAgent(second);

                assertTrue(
                                persistedSequence() > lastReserved);
        }

        @Test
        void shouldTerminateAfterAuthenticationFailure()
                        throws Exception {

                initializeSequence();

                responseStatus.set(401);

                Process process = startAgent();

                assertTrue(
                                process.waitFor(25, TimeUnit.SECONDS));

                assertEquals(1, process.exitValue());

                assertEquals(1, heartbeatCalls.get());

                String output = readOutput(process);

                assertTrue(
                                output.contains("AUTHENTICATION_FAILED"));

                assertFalse(output.contains(CREDENTIAL));

                assertEquals(1, persistedSequence());
        }

        @Test
        void shouldRejectMissingSequenceDuringNormalStartup()
                        throws Exception {

                Process process = startAgent();

                assertTrue(
                                process.waitFor(25, TimeUnit.SECONDS));

                assertEquals(1, process.exitValue());

                assertEquals(0, heartbeatCalls.get());

                assertFalse(
                                Files.exists(
                                                agentHome.resolve(
                                                                "heartbeat-sequence.json")));
        }

        @Test
        void shouldInitializeLegacySequenceExplicitly()
                        throws Exception {

                Process process = startAgent(
                                "--initialize-heartbeat-sequence");

                assertTrue(
                                process.waitFor(25, TimeUnit.SECONDS));

                assertEquals(0, process.exitValue());

                assertEquals(0, persistedSequence());

                assertEquals(0, heartbeatCalls.get());

                assertTrue(
                                readOutput(process).contains(
                                                "Heartbeat sequence initialized successfully"));
        }

        @Test
        void shouldRejectRepeatedLegacyInitialization()
                        throws Exception {

                initializeSequence();

                try (
                                var lock = AgentInstanceLock.acquire(agentHome)) {

                        new HeartbeatSequenceStore(lock)
                                        .reserveNext(identity);
                }

                Process process = startAgent(
                                "--initialize-heartbeat-sequence");

                assertTrue(
                                process.waitFor(25, TimeUnit.SECONDS));

                assertEquals(1, process.exitValue());

                assertEquals(1, persistedSequence());

                assertEquals(0, heartbeatCalls.get());
        }

        @Test
        void shouldRejectUnknownStartupArgument()
                        throws Exception {

                Process process = startAgent(
                                "--invalid-mode");

                assertTrue(
                                process.waitFor(25, TimeUnit.SECONDS));

                assertEquals(1, process.exitValue());

                assertEquals(0, heartbeatCalls.get());
        }
}