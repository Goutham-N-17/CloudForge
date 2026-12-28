package com.cloudforge.agent;

import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.identity.CredentialStore;
import com.cloudforge.agent.identity.EnrollmentAttemptStore;
import com.cloudforge.agent.json.AgentJson;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import java.time.Instant;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class NodeAgentApplicationTest {

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String TOKEN =
            "A".repeat(43);

    private static final String CREDENTIAL =
            "B".repeat(42) + "A";

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final Instant REGISTERED_AT =
            Instant.parse("2026-12-07T10:00:00Z");

    @TempDir
    Path temporaryDirectory;

    private HttpServer server;

    private URI controlPlaneUrl;

    private AtomicInteger registrationCalls;

    private AtomicInteger responseStatus;

    private AtomicReference<String> requestBody;

    private record ProcessResult(
            int exitCode,
            String output
    ) {
    }

    private Path agentHome() {
        return temporaryDirectory.resolve("agent");
    }

    private Path identityPath() {
        return agentHome().resolve("identity.json");
    }

    private Path markerPath() {
        return agentHome().resolve("enrollment.pending");
    }

    @BeforeEach
    void setUp() throws IOException {

        registrationCalls = new AtomicInteger();

        responseStatus = new AtomicInteger(201);

        requestBody = new AtomicReference<>();

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        controlPlaneUrl = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        server.createContext(
                "/api/v1/agents/register",

                exchange -> {

                    try {

                        registrationCalls.incrementAndGet();

                        requestBody.set(
                                new String(
                                        exchange.getRequestBody()
                                                .readAllBytes(),
                                        StandardCharsets.UTF_8
                                )
                        );

                        var json = AgentJson.createMapper()
                                .createObjectNode();

                        int status = responseStatus.get();

                        if (status == 201) {

                            json.put("nodeId", NODE_ID.toString());
                            json.put("nodeName", NODE_NAME);
                            json.put("status", "REGISTERING");
                            json.put("registrationEpoch", 1);
                            json.put("credential", CREDENTIAL);
                            json.put("heartbeatIntervalSeconds", 10);

                            json.put(
                                    "registeredAt",
                                    REGISTERED_AT.toString()
                            );

                        } else {

                            json.put("message", "Registration rejected");
                        }

                        byte[] bytes = json.toString()
                                .getBytes(StandardCharsets.UTF_8);

                        exchange.getResponseHeaders().set(
                                "Content-Type",
                                "application/json"
                        );

                        exchange.sendResponseHeaders(
                                status,
                                bytes.length
                        );

                        exchange.getResponseBody().write(bytes);

                    } finally {

                        exchange.close();
                    }
                }
        );

        server.start();
    }

    @AfterEach
    void tearDown() {

        if (server != null) {
            server.stop(0);
        }
    }

    private AgentIdentity identity() {

        return new AgentIdentity(
                1,
                controlPlaneUrl,
                NODE_ID,
                NODE_NAME,
                1,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    // Launch the real production application.

    private ProcessResult runAgent(
            URI url,
            String nodeName,
            String token
    ) throws Exception {

        String javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                "java"
        ).toString();

        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable,
                "-cp",
                System.getProperty("java.class.path"),
                NodeAgentApplication.class.getName(),
                "--initialize-only"
        );

        var environment = builder.environment();

        // Prevent inherited CloudForge configuration
        // from influencing test behavior.

        environment.keySet().removeIf(
                key -> key.startsWith("CLOUDFORGE_")
        );

        environment.put(
                "CLOUDFORGE_CONTROL_PLANE_URL",
                url.toString()
        );

        environment.put(
                "CLOUDFORGE_AGENT_HOME",
                agentHome().toString()
        );

        if (nodeName != null) {

            environment.put(
                    "CLOUDFORGE_NODE_NAME",
                    nodeName
            );
        }

        if (token != null) {

            environment.put(
                    "CLOUDFORGE_ENROLLMENT_TOKEN",
                    token
            );
        }

        Path outputFile = Files.createTempFile(
                temporaryDirectory,
                "agent-output-",
                ".log"
        );

        builder.redirectErrorStream(true);
        builder.redirectOutput(outputFile.toFile());

        Process process = builder.start();

        try {

            assertTrue(
                    process.waitFor(30, TimeUnit.SECONDS),
                    "Agent process timed out"
            );

            String output = Files.readString(outputFile);

            assertFalse(output.contains(TOKEN));
            assertFalse(output.contains(CREDENTIAL));

            return new ProcessResult(
                    process.exitValue(),
                    output
            );

        } finally {

            if (process.isAlive()) {

                process.destroyForcibly();

                process.waitFor(
                        5,
                        TimeUnit.SECONDS
                );
            }
        }
    }

    private ProcessResult enroll() throws Exception {

        return runAgent(
                controlPlaneUrl,
                NODE_NAME,
                TOKEN
        );
    }

    private AgentIdentity loadIdentity()
            throws IOException {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            return new CredentialStore(lock)
                    .load().orElseThrow();
        }
    }

    // First enrollment

    @Test
    void shouldEnrollNewAgentThroughRealApplication()
            throws Exception {

        ProcessResult result = enroll();

        assertEquals(0, result.exitCode());

        assertTrue(
                result.output().contains(
                        "Agent identity initialized successfully"
                )
        );

        assertEquals(1, registrationCalls.get());

        assertEquals(identity(), loadIdentity());

        assertFalse(Files.exists(markerPath()));

        var json = AgentJson.createMapper()
                .readTree(requestBody.get());

        assertEquals(
                NODE_NAME,
                json.path("nodeName").asText()
        );

        assertEquals(
                TOKEN,
                json.path("enrollmentToken").asText()
        );

        assertEquals(
                "Linux",
                json.path("platform").asText()
        );

        assertFalse(
                json.path("hostname").asText().isBlank()
        );

        assertFalse(
                json.path("architecture").asText().isBlank()
        );

        assertTrue(
                json.path("cpuCapacityMillicores").asInt() > 0
        );

        assertTrue(
                json.path("memoryCapacityMib").asLong() > 0
        );

        // The version of the poms, passed by Maven: never a literal
        // that a release could leave behind.
        assertEquals(
                System.getProperty("cloudforge.expected.version"),
                json.path("agentVersion").asText()
        );
    }

    // Restart and identity reuse

    @Test
    void shouldRestartWithoutEnrollmentToken()
            throws Exception {

        assertEquals(0, enroll().exitCode());

        AgentIdentity original = loadIdentity();

        ProcessResult restarted = runAgent(
                controlPlaneUrl,
                null,
                null
        );

        assertEquals(0, restarted.exitCode());

        assertEquals(1, registrationCalls.get());

        assertEquals(original, loadIdentity());
    }

    @Test
    void shouldIgnoreInvalidTokenForExistingIdentity()
            throws Exception {

        assertEquals(0, enroll().exitCode());

        ProcessResult restarted = runAgent(
                controlPlaneUrl,
                NODE_NAME,
                "invalid-token"
        );

        assertEquals(0, restarted.exitCode());

        assertEquals(1, registrationCalls.get());

        assertEquals(identity(), loadIdentity());
    }

    // Missing configuration

    @Test
    void shouldRejectMissingEnrollmentToken()
            throws Exception {

        ProcessResult result = runAgent(
                controlPlaneUrl,
                NODE_NAME,
                null
        );

        assertEquals(1, result.exitCode());

        assertEquals(0, registrationCalls.get());

        assertFalse(Files.exists(identityPath()));

        assertFalse(Files.exists(markerPath()));
    }

    @Test
    void shouldRejectMissingNodeName()
            throws Exception {

        ProcessResult result = runAgent(
                controlPlaneUrl,
                null,
                TOKEN
        );

        assertEquals(1, result.exitCode());

        assertEquals(0, registrationCalls.get());

        assertFalse(Files.exists(markerPath()));
    }

    // Unresolved enrollment recovery

    @Test
    void shouldRejectUnresolvedEnrollment()
            throws Exception {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            new EnrollmentAttemptStore(lock).createNew(
                    EnrollmentAttemptStore.Attempt.create(
                            controlPlaneUrl,
                            NODE_NAME
                    )
            );
        }

        ProcessResult result = enroll();

        assertEquals(1, result.exitCode());

        assertEquals(0, registrationCalls.get());

        assertTrue(Files.exists(markerPath()));

        assertFalse(Files.exists(identityPath()));
    }

    // Corrupted identity

    @Test
    void shouldRejectCorruptedPersistentIdentity()
            throws Exception {

        assertEquals(0, enroll().exitCode());

        Files.writeString(identityPath(), "{}");

        ProcessResult result = enroll();

        assertEquals(1, result.exitCode());

        assertEquals(1, registrationCalls.get());

        assertEquals(
                "{}",
                Files.readString(identityPath())
        );
    }

    // Configuration binding

    @Test
    void shouldRejectChangedNodeName()
            throws Exception {

        assertEquals(0, enroll().exitCode());

        ProcessResult result = runAgent(
                controlPlaneUrl,
                "another-node",
                TOKEN
        );

        assertEquals(1, result.exitCode());

        assertEquals(1, registrationCalls.get());

        assertEquals(identity(), loadIdentity());
    }

    @Test
    void shouldRejectChangedControlPlaneUrl()
            throws Exception {

        assertEquals(0, enroll().exitCode());

        URI differentUrl = URI.create(
                "http://127.0.0.1:"
                        + (controlPlaneUrl.getPort() == 8081
                            ? 8082 : 8081)
        );

        ProcessResult result = runAgent(
                differentUrl,
                NODE_NAME,
                TOKEN
        );

        assertEquals(1, result.exitCode());

        assertEquals(1, registrationCalls.get());

        assertEquals(identity(), loadIdentity());
    }

    // Exclusive process ownership

    @Test
    void shouldRejectStartupWhenLockAlreadyHeld()
            throws Exception {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            ProcessResult result = enroll();

            assertEquals(1, result.exitCode());

            assertTrue(lock.isHeld());

            assertEquals(0, registrationCalls.get());

            assertFalse(Files.exists(markerPath()));
        }
    }

    // Server rejection

    @Test
    void shouldPreserveMarkerAfterServerRejection()
            throws Exception {

        responseStatus.set(401);

        ProcessResult result = enroll();

        assertEquals(1, result.exitCode());

        assertTrue(
                result.output().contains(
                        "ENROLLMENT_TOKEN_REJECTED"
                )
        );

        assertEquals(1, registrationCalls.get());

        assertTrue(Files.exists(markerPath()));

        assertFalse(Files.exists(identityPath()));

        // Restart must not retry unresolved enrollment.

        assertEquals(1, enroll().exitCode());

        assertEquals(1, registrationCalls.get());
    }

    // Recover matching identity and pending marker

    @Test
    void shouldFinalizeMatchingPendingEnrollment()
            throws Exception {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            new EnrollmentAttemptStore(lock).createNew(
                    EnrollmentAttemptStore.Attempt.create(
                            controlPlaneUrl,
                            NODE_NAME
                    )
            );

            new CredentialStore(lock).saveNew(identity());
        }

        ProcessResult result = runAgent(
                controlPlaneUrl,
                null,
                null
        );

        assertEquals(0, result.exitCode());

        assertEquals(0, registrationCalls.get());

        assertFalse(Files.exists(markerPath()));

        assertEquals(identity(), loadIdentity());
    }
}