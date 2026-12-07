package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.identity.AgentInstanceLock;
import com.cloudforge.agent.identity.CredentialStore;
import com.cloudforge.agent.identity.EnrollmentAttemptStore;
import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class AgentEnrollmentServiceTest {

    private static final URI URL =
            URI.create("http://127.0.0.1:8080");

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

    private AgentInstanceLock lock;

    private CredentialStore credentials;

    private EnrollmentAttemptStore attempts;

    private AtomicInteger registrationCalls;

    private AtomicInteger tokenReads;

    private Path agentHome() {

        return temporaryDirectory.resolve("agent");
    }

    private AgentConfig config(
            URI url,
            String name
    ) {

        return new AgentConfig(
                url,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                name,
                agentHome()
        );
    }

    private AgentConfig config() {

        return config(URL, NODE_NAME);
    }

    private AgentRegistrationResponse response() {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                NodeStatus.REGISTERING,
                1,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    private AgentIdentity identity() {

        return AgentIdentity.fromRegistration(
                URL,
                response()
        );
    }

    private AgentRegistrationRequest request(
            String token,
            String name
    ) {

        return new AgentRegistrationRequest(
                token,
                name,
                "cloudforge-host",
                "Linux",
                "amd64",
                "6.8.0",
                "0.1.0-SNAPSHOT",
                4000,
                8192L,
                102400L
        );
    }

    private Optional<EnrollmentInput> readToken() {

        tokenReads.incrementAndGet();

        return Optional.of(
                new EnrollmentInput(TOKEN)
        );
    }

    @BeforeEach
    void setUp() throws IOException {

        lock = AgentInstanceLock.acquire(agentHome());

        credentials = new CredentialStore(lock);

        attempts = new EnrollmentAttemptStore(lock);

        registrationCalls = new AtomicInteger();

        tokenReads = new AtomicInteger();
    }

    @AfterEach
    void tearDown() throws IOException {

        if (lock != null) {

            lock.close();
        }
    }

    private AgentEnrollmentService service(
            AgentConfig config,
            AgentEnrollmentService.RegistrationClient client,
            Supplier<Optional<EnrollmentInput>> tokenSupplier
    ) {

        return new AgentEnrollmentService(

                config,

                lock,

                request -> {

                    registrationCalls.incrementAndGet();

                    return client.register(request);
                },

                this::request,

                tokenSupplier
        );
    }

    private AgentEnrollmentService service() {

        return service(
                config(),
                request -> response(),
                this::readToken
        );
    }

    // Successful enrollment

    @Test
    void shouldEnrollAndPersistNewAgent()
            throws Exception {

        AgentIdentity result =
                service().initialize();

        assertEquals(identity(), result);

        assertEquals(
                result,
                credentials.load().orElseThrow()
        );

        assertTrue(attempts.load().isEmpty());

        assertEquals(1, registrationCalls.get());

        assertEquals(1, tokenReads.get());
    }

    @Test
    void shouldPersistMarkerBeforeRegistration()
            throws Exception {

        AgentEnrollmentService service = service(

                config(),

                request -> {

                    assertTrue(
                            attempts.load().isPresent()
                    );

                    assertTrue(
                            credentials.load().isEmpty()
                    );

                    assertEquals(
                            TOKEN,
                            request.enrollmentToken()
                    );

                    assertEquals(
                            NODE_NAME,
                            request.nodeName()
                    );

                    return response();
                },

                this::readToken
        );

        assertEquals(
                identity(),
                service.initialize()
        );
    }

    // Existing identity reuse

    @Test
    void shouldReuseIdentityWithoutReadingToken()
            throws Exception {

        credentials.saveNew(identity());

        AgentIdentity result =
                service().initialize();

        assertEquals(identity(), result);

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldReuseIdentityWithoutConfiguredNodeName()
            throws Exception {

        credentials.saveNew(identity());

        AgentEnrollmentService service = service(
                config(URL, null),
                request -> response(),
                this::readToken
        );

        assertEquals(
                identity(),
                service.initialize()
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldNotRegisterAgainAfterInitialization()
            throws Exception {

        AgentEnrollmentService service = service();

        AgentIdentity first = service.initialize();

        AgentIdentity second = service.initialize();

        assertEquals(first, second);

        assertEquals(1, registrationCalls.get());

        assertEquals(1, tokenReads.get());
    }

    // Recovery after interrupted enrollment

    @Test
    void shouldRecoverMatchingIdentityAndMarker()
            throws Exception {

        attempts.createNew(
                EnrollmentAttemptStore.Attempt.create(
                        URL,
                        NODE_NAME
                )
        );

        credentials.saveNew(identity());

        assertEquals(
                identity(),
                service().initialize()
        );

        assertTrue(attempts.load().isEmpty());

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldRejectUnresolvedEnrollment()
            throws IOException {

        var pending =
                EnrollmentAttemptStore.Attempt.create(
                        URL,
                        NODE_NAME
                );

        attempts.createNew(pending);

        assertThrows(
                IOException.class,
                () -> service().initialize()
        );

        assertEquals(
                pending,
                attempts.load().orElseThrow()
        );

        assertTrue(credentials.load().isEmpty());

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldRejectMismatchingPendingMarker()
            throws IOException {

        attempts.createNew(
                EnrollmentAttemptStore.Attempt.create(
                        URL,
                        "another-node"
                )
        );

        credentials.saveNew(identity());

        assertThrows(
                IOException.class,
                () -> service().initialize()
        );

        assertTrue(attempts.load().isPresent());

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    // Configuration binding

    @Test
    void shouldRejectDifferentControlPlane()
            throws IOException {

        credentials.saveNew(identity());

        AgentEnrollmentService service = service(

                config(
                        URI.create("http://127.0.0.1:8081"),
                        NODE_NAME
                ),

                request -> response(),

                this::readToken
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldRejectDifferentNodeName()
            throws IOException {

        credentials.saveNew(identity());

        AgentEnrollmentService service = service(
                config(URL, "another-node"),
                request -> response(),
                this::readToken
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    // Missing enrollment inputs

    @Test
    void shouldRejectMissingNodeName()
            throws IOException {

        AgentEnrollmentService service = service(
                config(URL, null),
                request -> response(),
                this::readToken
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, tokenReads.get());

        assertEquals(0, registrationCalls.get());

        assertTrue(attempts.load().isEmpty());
    }

    @Test
    void shouldRejectMissingEnrollmentToken()
            throws IOException {

        AgentEnrollmentService service = service(
                config(),
                request -> response(),
                Optional::empty
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, registrationCalls.get());

        assertTrue(attempts.load().isEmpty());
    }

    @Test
    void shouldRejectInvalidEnrollmentToken()
            throws IOException {

        AgentEnrollmentService service = service(
                config(),
                request -> response(),
                () -> Optional.of(
                        new EnrollmentInput("invalid")
                )
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, registrationCalls.get());

        assertTrue(attempts.load().isEmpty());
    }

    // Registration failure handling

    @Test
    void shouldPreserveMarkerAfterTransportFailure()
            throws IOException {

        AgentEnrollmentService service = service(

                config(),

                request -> {

                    throw new IOException(
                            "fictional-sensitive-network-error"
                    );
                },

                this::readToken
        );

        IOException exception = assertThrows(
                IOException.class,
                service::initialize
        );

        assertFalse(
                exception.toString().contains(
                        "fictional-sensitive-network-error"
                )
        );

        assertNull(exception.getCause());

        assertTrue(attempts.load().isPresent());

        assertTrue(credentials.load().isEmpty());

        assertEquals(1, registrationCalls.get());

        // No automatic retry on the next initialization.

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(1, registrationCalls.get());

        assertEquals(1, tokenReads.get());
    }

    @Test
    void shouldPreserveMarkerAfterTokenRejection()
            throws IOException {

        AgentEnrollmentService service = service(

                config(),

                request -> {

                    throw new RegistrationException(
                            RegistrationFailureReason
                                    .ENROLLMENT_TOKEN_REJECTED,
                            401
                    );
                },

                this::readToken
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        service::initialize
                );

        assertEquals(
                RegistrationOutcome.REJECTED,
                exception.outcome()
        );

        assertTrue(attempts.load().isPresent());

        assertTrue(credentials.load().isEmpty());

        assertEquals(1, registrationCalls.get());
    }

    @Test
    void shouldPreserveMarkerAfterInterruption()
            throws IOException {

        AgentEnrollmentService service = service(

                config(),

                request -> {

                    throw new InterruptedException(
                            "Interrupted"
                    );
                },

                this::readToken
        );

        assertThrows(
                InterruptedException.class,
                service::initialize
        );

        assertTrue(attempts.load().isPresent());

        assertTrue(credentials.load().isEmpty());

        assertEquals(1, registrationCalls.get());
    }

    @Test
    void shouldRejectMismatchingRegistrationResponse()
            throws IOException {

        AgentEnrollmentService service = service(

                config(),

                request -> new AgentRegistrationResponse(
                        NODE_ID,
                        "another-node",
                        NodeStatus.REGISTERING,
                        1,
                        CREDENTIAL,
                        10,
                        REGISTERED_AT
                ),

                this::readToken
        );

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertTrue(attempts.load().isPresent());

        assertTrue(credentials.load().isEmpty());
    }

    // Corrupted local state

    @Test
    void shouldRejectCorruptedIdentity()
            throws IOException {

        credentials.saveNew(identity());

        Files.writeString(
                agentHome().resolve("identity.json"),
                "{}"
        );

        assertThrows(
                IOException.class,
                () -> service().initialize()
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldRejectCorruptedMarker()
            throws IOException {

        attempts.createNew(
                EnrollmentAttemptStore.Attempt.create(
                        URL,
                        NODE_NAME
                )
        );

        Files.writeString(
                agentHome().resolve("enrollment.pending"),
                "{}"
        );

        assertThrows(
                IOException.class,
                () -> service().initialize()
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }

    @Test
    void shouldRejectInitializationWithoutLock()
            throws IOException {

        AgentEnrollmentService service = service();

        lock.close();

        assertThrows(
                IOException.class,
                service::initialize
        );

        assertEquals(0, registrationCalls.get());

        assertEquals(0, tokenReads.get());
    }
}