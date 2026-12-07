package com.cloudforge.agent.identity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.net.URI;

import java.nio.file.Files;
import java.nio.file.Path;

import java.time.Instant;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class PersistenceIntegrationTest {

    private static final URI URL =
            URI.create("http://127.0.0.1:8080");

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    @TempDir
    Path temporaryDirectory;

    private Path agentHome() {
        return temporaryDirectory.resolve("agent");
    }

    private static AgentIdentity identity() {

        return new AgentIdentity(
                1,
                URL,
                NODE_ID,
                NODE_NAME,
                1,
                CREDENTIAL,
                10,
                Instant.parse("2026-12-07T10:00:00Z")
        );
    }

    private static EnrollmentAttemptStore.Attempt attempt() {

        return EnrollmentAttemptStore.Attempt.create(
                URL,
                NODE_NAME
        );
    }

    // ==========================================
    // External process crash simulation
    // ==========================================

    public static class PersistenceProbe {

        public static void main(String[] args)
                throws Exception {

            Path home = Path.of(args[0]);

            String stage = args[1];

            try (AgentInstanceLock lock =
                         AgentInstanceLock.acquire(home)) {

                CredentialStore credentials =
                        new CredentialStore(lock);

                EnrollmentAttemptStore attempts =
                        new EnrollmentAttemptStore(lock);

                if ("LOCK_ONLY".equals(stage)) {

                    Runtime.getRuntime().halt(0);
                }

                var pending = attempt();

                attempts.createNew(pending);

                if ("MARKER_SAVED".equals(stage)) {

                    Runtime.getRuntime().halt(0);
                }

                credentials.saveNew(identity());

                if ("IDENTITY_SAVED".equals(stage)) {

                    Runtime.getRuntime().halt(0);
                }

                if ("COMPLETED".equals(stage)) {

                    attempts.clearAfterIdentity(pending);

                    Runtime.getRuntime().halt(0);
                }

                throw new IllegalArgumentException(
                        "Unsupported persistence stage"
                );
            }
        }
    }

    private void runExternalProcess(String stage)
            throws Exception {

        String javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                "java"
        ).toString();

        Process process = new ProcessBuilder(

                javaExecutable,

                "-cp",

                System.getProperty("java.class.path"),

                PersistenceProbe.class.getName(),

                agentHome().toString(),

                stage

        ).redirectErrorStream(true).start();

        try {

            assertTrue(
                    process.waitFor(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Persistence probe timed out"
            );

            assertEquals(
                    0,
                    process.exitValue()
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

    // ==========================================
    // Process termination and recovery
    // ==========================================

    @Test
    void shouldReleaseOsLockAfterProcessTermination()
            throws Exception {

        runExternalProcess("LOCK_ONLY");

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            assertTrue(lock.isHeld());

            assertTrue(
                    new CredentialStore(lock)
                            .load().isEmpty()
            );

            assertTrue(
                    new EnrollmentAttemptStore(lock)
                            .load().isEmpty()
            );
        }
    }

    @Test
    void shouldPreservePendingMarkerAfterProcessTermination()
            throws Exception {

        runExternalProcess("MARKER_SAVED");

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            var pending =
                    new EnrollmentAttemptStore(lock)
                            .load().orElseThrow();

            assertEquals(
                    NODE_NAME,
                    pending.nodeName()
            );

            assertEquals(
                    URL,
                    pending.controlPlaneUrl()
            );

            assertTrue(
                    new CredentialStore(lock)
                            .load().isEmpty()
            );
        }
    }

    @Test
    void shouldRecoverIdentityAndMarkerAfterProcessTermination()
            throws Exception {

        runExternalProcess("IDENTITY_SAVED");

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            CredentialStore credentials =
                    new CredentialStore(lock);

            EnrollmentAttemptStore attempts =
                    new EnrollmentAttemptStore(lock);

            AgentIdentity persisted =
                    credentials.load().orElseThrow();

            var pending =
                    attempts.load().orElseThrow();

            assertEquals(identity(), persisted);

            assertTrue(pending.matches(persisted));

            attempts.clearAfterIdentity(pending);

            assertTrue(attempts.load().isEmpty());

            assertEquals(
                    identity(),
                    credentials.load().orElseThrow()
            );
        }
    }

    @Test
    void shouldPreserveCompletedEnrollmentAfterProcessTermination()
            throws Exception {

        runExternalProcess("COMPLETED");

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            assertEquals(
                    identity(),
                    new CredentialStore(lock)
                            .load().orElseThrow()
            );

            assertTrue(
                    new EnrollmentAttemptStore(lock)
                            .load().isEmpty()
            );
        }
    }

    // ==========================================
    // Concurrent persistence operations
    // ==========================================

    @FunctionalInterface
    private interface IoOperation {

        void execute() throws IOException;
    }

    private static boolean executeOperation(
            CountDownLatch start,
            IoOperation operation
    ) throws InterruptedException {

        start.await();

        try {

            operation.execute();

            return true;

        } catch (IOException exception) {

            return false;
        }
    }

    private static void assertExactlyOneSucceeds(
            IoOperation first,
            IoOperation second
    ) throws Exception {

        CountDownLatch start =
                new CountDownLatch(1);

        var executor =
                Executors.newFixedThreadPool(2);

        try {

            var firstResult = executor.submit(
                    () -> executeOperation(start, first)
            );

            var secondResult = executor.submit(
                    () -> executeOperation(start, second)
            );

            start.countDown();

            boolean firstSucceeded =
                    firstResult.get(
                            15,
                            TimeUnit.SECONDS
                    );

            boolean secondSucceeded =
                    secondResult.get(
                            15,
                            TimeUnit.SECONDS
                    );

            assertNotEquals(
                    firstSucceeded,
                    secondSucceeded
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void shouldAllowOnlyOneConcurrentIdentitySave()
            throws Exception {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            CredentialStore first =
                    new CredentialStore(lock);

            CredentialStore second =
                    new CredentialStore(lock);

            assertExactlyOneSucceeds(

                    () -> first.saveNew(identity()),

                    () -> second.saveNew(identity())
            );

            assertEquals(
                    identity(),
                    first.load().orElseThrow()
            );
        }
    }

    @Test
    void shouldAllowOnlyOneConcurrentMarkerCreation()
            throws Exception {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            EnrollmentAttemptStore first =
                    new EnrollmentAttemptStore(lock);

            EnrollmentAttemptStore second =
                    new EnrollmentAttemptStore(lock);

            var firstAttempt = attempt();

            var secondAttempt = attempt();

            assertExactlyOneSucceeds(

                    () -> first.createNew(firstAttempt),

                    () -> second.createNew(secondAttempt)
            );

            var persisted =
                    first.load().orElseThrow();

            assertTrue(
                    persisted.equals(firstAttempt)
                            || persisted.equals(secondAttempt)
            );
        }
    }

    // ==========================================
    // Fail-closed storage behavior
    // ==========================================

    @Test
    void shouldRejectNewEnrollmentWhenIdentityIsCorrupted()
            throws IOException {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            CredentialStore credentials =
                    new CredentialStore(lock);

            EnrollmentAttemptStore attempts =
                    new EnrollmentAttemptStore(lock);

            credentials.saveNew(identity());

            Path identityPath =
                    agentHome().resolve("identity.json");

            Files.writeString(
                    identityPath,
                    "{}"
            );

            assertThrows(
                    IOException.class,

                    () -> attempts.createNew(attempt())
            );

            assertTrue(attempts.load().isEmpty());

            assertEquals(
                    "{}",
                    Files.readString(identityPath)
            );
        }
    }

    @Test
    void shouldPreserveIdentityWhenPendingMarkerIsCorrupted()
            throws IOException {

        try (AgentInstanceLock lock =
                     AgentInstanceLock.acquire(agentHome())) {

            CredentialStore credentials =
                    new CredentialStore(lock);

            EnrollmentAttemptStore attempts =
                    new EnrollmentAttemptStore(lock);

            var pending = attempt();

            attempts.createNew(pending);

            credentials.saveNew(identity());

            Path markerPath =
                    agentHome().resolve(
                            "enrollment.pending"
                    );

            Files.writeString(
                    markerPath,
                    "{}"
            );

            assertThrows(
                    IOException.class,
                    () -> attempts.clearAfterIdentity(
                            pending
                    )
            );

            assertEquals(
                    identity(),
                    credentials.load().orElseThrow()
            );

            assertEquals(
                    "{}",
                    Files.readString(markerPath)
            );
        }
    }
}