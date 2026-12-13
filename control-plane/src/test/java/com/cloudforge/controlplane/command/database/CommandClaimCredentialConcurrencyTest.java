package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;
import com.cloudforge.controlplane.command.dto.CommandCreationRequest;

import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.command.service.CommandClaimService;
import com.cloudforge.controlplane.command.service.CommandCreationService;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Optional;
import java.util.UUID;

import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandClaimCredentialConcurrencyTest {

        // ========================================================
        // A. Production dependencies
        // ========================================================

        @Autowired
        private CommandClaimService claimService;

        @Autowired
        private CommandCreationService creationService;

        @Autowired
        private NodeCredentialService credentialService;

        @Autowired
        private NodeRepository nodes;

        @MockitoSpyBean
        private CommandLeaseTokenService leaseTokenService;

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private Clock clock;

        // ========================================================
        // B. Test state
        // ========================================================

        private TransactionTemplate transaction;

        private ExecutorService executor;

        private UUID nodeId;

        private IssuedNodeCredential originalCredential;

        private long registrationEpoch;

        private boolean safeDatabase;

        // ========================================================
        // C. Supported concurrency scenarios
        // ========================================================

        enum CredentialFirstScenario {

                REVOCATION_COMMITS(false, false),

                ROTATION_COMMITS(true, false),

                REVOCATION_ROLLS_BACK(false, true),

                ROTATION_ROLLS_BACK(true, true);

                final boolean rotate;

                final boolean rollback;

                CredentialFirstScenario(
                                boolean rotate,
                                boolean rollback) {

                        this.rotate = rotate;

                        this.rollback = rollback;
                }
        }

        enum ClaimFirstScenario {

                CLAIM_BEFORE_REVOCATION,

                CLAIM_BEFORE_ROTATION
        }

        // ========================================================
        // D. Test setup
        // ========================================================

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                safeDatabase = true;

                transaction = new TransactionTemplate(transactionManager);

                transaction.setPropagationBehavior(
                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(
                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(25);

                executor = Executors.newFixedThreadPool(2);

                nodeId = UUID.randomUUID();

                createAuthenticatedNode();
        }

        private Instant now() {

                return clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);
        }

        private void configureTimeouts() {

                jdbc.execute(
                                "SET LOCAL lock_timeout = '15s'");

                jdbc.execute(
                                "SET LOCAL statement_timeout = '20s'");
        }

        // ========================================================
        // E. Authenticated node fixture
        // ========================================================

        private void createAuthenticatedNode() {

                originalCredential = transaction.execute(status -> {

                        configureTimeouts();

                        java.sql.Timestamp fixtureTimestamp = java.sql.Timestamp.from(now());

                        jdbc.update(
                                        """
                                                        INSERT INTO nodes (
                                                            id,
                                                            node_name,
                                                            hostname,
                                                            platform,
                                                            architecture,
                                                            agent_version,
                                                            cpu_capacity_millicores,
                                                            memory_capacity_mib,
                                                            status,
                                                            status_changed_at,
                                                            created_at,
                                                            updated_at
                                                        )
                                                        VALUES (
                                                            ?, ?, 'test-host',
                                                            'Linux', 'x86_64',
                                                            '0.1.0-SNAPSHOT',
                                                            4000, 8192,
                                                            'REGISTERING',
                                                            ?, ?, ?
                                                        )
                                                        """,
                                        nodeId,
                                        "command-claim-credential-race-" + nodeId,
                                        fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        IssuedNodeCredential issued = credentialService.issueInitialCredential(
                                        node);

                        registrationEpoch = node.getRegistrationEpoch();

                        Instant heartbeatAt = now();

                        node.acceptHeartbeat(
                                        registrationEpoch,
                                        1L,
                                        10.0,
                                        1024L,
                                        null,
                                        0,
                                        heartbeatAt);

                        node.markReady(heartbeatAt);

                        nodes.flush();

                        return issued;
                });

                assertNotNull(originalCredential);
        }

        // ========================================================
        // F. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() throws InterruptedException {

                if (executor != null) {

                        executor.shutdownNow();

                        assertTrue(
                                        executor.awaitTermination(
                                                        30,
                                                        TimeUnit.SECONDS),
                                        "Concurrency workers did not terminate");
                }

                if (!safeDatabase
                                || transaction == null
                                || nodeId == null) {

                        return;
                }

                transaction.executeWithoutResult(status -> {

                        configureTimeouts();

                        jdbc.update(
                                        """
                                                        DELETE FROM command_attempts
                                                        WHERE command_id IN (
                                                            SELECT id
                                                            FROM commands
                                                            WHERE node_id = ?
                                                        )
                                                        """,
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM commands WHERE node_id = ?",
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM node_credentials WHERE node_id = ?",
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM nodes WHERE id = ?",
                                        nodeId);
                });

                originalCredential = null;
        }

        // ========================================================
        // G. Command and credential operations
        // ========================================================

        private UUID createCommand() {

                return creationService.create(
                                CommandCreationRequest.withDefaults(
                                                nodeId,
                                                CommandType.NO_OP,
                                                objectMapper.createObjectNode(),
                                                UUID.randomUUID()))
                                .commandId();
        }

        private Optional<CommandClaimResponse> claim(
                        String credential) {

                return claimService.claim(
                                nodeId,
                                credential,
                                new CommandClaimRequest(
                                                registrationEpoch));
        }

        private Optional<CommandClaimResponse> claimOriginal() {

                return claim(
                                originalCredential.rawCredential());
        }

        private IssuedNodeCredential changeCredential(
                        boolean rotate) {

                if (rotate) {

                        return credentialService.rotateCredential(
                                        nodeId);
                }

                credentialService.revokeCredential(
                                nodeId,
                                "Command claim credential race test");

                return null;
        }

        // ========================================================
        // H. Synchronization helpers
        // ========================================================

        private int currentBackendPid() {

                return jdbc.queryForObject(
                                "SELECT pg_backend_pid()",
                                Integer.class);
        }

        private static void awaitLatch(
                        CountDownLatch latch,
                        String description) {

                try {

                        assertTrue(
                                        latch.await(
                                                        20,
                                                        TimeUnit.SECONDS),
                                        description);

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(
                                        "Concurrency worker interrupted",
                                        exception);
                }
        }

        private void awaitDatabaseBlocking(
                        int blockerPid) throws InterruptedException {

                long deadline = System.nanoTime()
                                + Duration.ofSeconds(8).toNanos();

                while (System.nanoTime() < deadline) {

                        Integer blockedPid = jdbc.queryForObject(
                                        """
                                                        SELECT MIN(pid)
                                                        FROM pg_stat_activity
                                                        WHERE datname = current_database()
                                                          AND pid <> ?
                                                          AND ? = ANY(
                                                              pg_blocking_pids(pid)
                                                          )
                                                        """,
                                        Integer.class,
                                        blockerPid,
                                        blockerPid);

                        if (blockedPid != null) {

                                assertNotEquals(
                                                blockerPid,
                                                blockedPid);

                                System.out.println(
                                                "[LOCK VERIFIED] backend "
                                                                + blockedPid
                                                                + " waits for backend "
                                                                + blockerPid);

                                return;
                        }

                        Thread.sleep(25);
                }

                fail(
                                "Expected PostgreSQL blocking relationship "
                                                + "was not observed");
        }

        // ========================================================
        // I. Database verification helpers
        // ========================================================

        private void assertCommandState(
                        UUID commandId,
                        String expectedStatus,
                        int expectedAttempts) {

                assertEquals(
                                expectedStatus,
                                jdbc.queryForObject(
                                                """
                                                                SELECT status
                                                                FROM commands
                                                                WHERE id = ?
                                                                """,
                                                String.class,
                                                commandId));

                assertEquals(
                                expectedAttempts,
                                jdbc.queryForObject(
                                                """
                                                                SELECT attempt_count
                                                                FROM commands
                                                                WHERE id = ?
                                                                """,
                                                Integer.class,
                                                commandId));

                assertEquals(
                                (long) expectedAttempts,
                                jdbc.queryForObject(
                                                """
                                                                SELECT COUNT(*)
                                                                FROM command_attempts
                                                                WHERE command_id = ?
                                                                """,
                                                Long.class,
                                                commandId));
        }

        private void assertCredentialState(
                        UUID credentialId,
                        boolean expectedActive) {

                assertEquals(
                                expectedActive,
                                jdbc.queryForObject(
                                                """
                                                                SELECT revoked_at IS NULL
                                                                FROM node_credentials
                                                                WHERE id = ?
                                                                """,
                                                Boolean.class,
                                                credentialId));
        }

        private void assertCredentialCounts(
                        long expectedTotal,
                        long expectedActive) {

                assertEquals(
                                expectedTotal,
                                jdbc.queryForObject(
                                                """
                                                                SELECT COUNT(*)
                                                                FROM node_credentials
                                                                WHERE node_id = ?
                                                                """,
                                                Long.class,
                                                nodeId));

                assertEquals(
                                expectedActive,
                                jdbc.queryForObject(
                                                """
                                                                SELECT COUNT(*)
                                                                FROM node_credentials
                                                                WHERE node_id = ?
                                                                  AND revoked_at IS NULL
                                                                """,
                                                Long.class,
                                                nodeId));
        }

        private void assertSuccessfulClaim(
                        Optional<CommandClaimResponse> result,
                        UUID commandId) {

                CommandClaimResponse response = result.orElseThrow();

                assertEquals(
                                commandId,
                                response.commandId());

                assertEquals(
                                1,
                                response.attemptNumber());

                assertEquals(
                                registrationEpoch,
                                response.registrationEpoch());

                assertCommandState(
                                commandId,
                                "CLAIMED",
                                1);
        }

        private void assertRejectedClaim(
                        Future<Optional<CommandClaimResponse>> future) {

                ExecutionException failure = assertThrows(
                                ExecutionException.class,
                                () -> future.get(
                                                20,
                                                TimeUnit.SECONDS));

                assertInstanceOf(
                                AuthenticationException.class,
                                failure.getCause());
        }

        // ========================================================
        // J. Credential operation acquires lock first
        // ========================================================

        @ParameterizedTest
        @EnumSource(CredentialFirstScenario.class)
        void shouldObserveCommittedCredentialState(
                        CredentialFirstScenario scenario) throws Exception {

                UUID commandId = createCommand();

                CountDownLatch credentialChanged = new CountDownLatch(1);

                CountDownLatch releaseCredentialTransaction = new CountDownLatch(1);

                CountDownLatch claimStarted = new CountDownLatch(1);

                CompletableFuture<Integer> credentialBackend = new CompletableFuture<>();

                Future<IssuedNodeCredential> credentialFuture = executor.submit(
                                () -> transaction.execute(status -> {

                                        configureTimeouts();

                                        credentialBackend.complete(
                                                        currentBackendPid());

                                        IssuedNodeCredential replacement = changeCredential(
                                                        scenario.rotate);

                                        credentialChanged.countDown();

                                        awaitLatch(
                                                        releaseCredentialTransaction,
                                                        "Credential transaction "
                                                                        + "was not released");

                                        if (scenario.rollback) {

                                                status.setRollbackOnly();
                                        }

                                        return replacement;
                                }));

                try {

                        awaitLatch(
                                        credentialChanged,
                                        "Credential operation did not complete");

                        Future<Optional<CommandClaimResponse>> claimFuture = executor.submit(() -> {

                                claimStarted.countDown();

                                return claimOriginal();
                        });

                        awaitLatch(
                                        claimStarted,
                                        "Claim worker did not start");

                        awaitDatabaseBlocking(
                                        credentialBackend.get(
                                                        5,
                                                        TimeUnit.SECONDS));

                        assertFalse(
                                        claimFuture.isDone());

                        // Allocation must not have committed.

                        assertCommandState(
                                        commandId,
                                        "PENDING",
                                        0);

                        releaseCredentialTransaction.countDown();

                        IssuedNodeCredential replacement = credentialFuture.get(
                                        20,
                                        TimeUnit.SECONDS);

                        if (scenario.rollback) {

                                assertSuccessfulClaim(
                                                claimFuture.get(
                                                                20,
                                                                TimeUnit.SECONDS),
                                                commandId);

                                assertCredentialState(
                                                originalCredential.credentialId(),
                                                true);

                                assertCredentialCounts(1, 1);

                                if (scenario.rotate) {

                                        assertNotNull(replacement);

                                        assertEquals(
                                                        0L,
                                                        jdbc.queryForObject(
                                                                        """
                                                                                        SELECT COUNT(*)
                                                                                        FROM node_credentials
                                                                                        WHERE id = ?
                                                                                        """,
                                                                        Long.class,
                                                                        replacement.credentialId()));
                                }

                        } else {

                                assertRejectedClaim(claimFuture);

                                assertCommandState(
                                                commandId,
                                                "PENDING",
                                                0);

                                assertCredentialState(
                                                originalCredential.credentialId(),
                                                false);

                                if (scenario.rotate) {

                                        assertNotNull(replacement);

                                        assertCredentialCounts(2, 1);

                                        assertCredentialState(
                                                        replacement.credentialId(),
                                                        true);

                                        assertSuccessfulClaim(
                                                        claim(replacement.rawCredential()),
                                                        commandId);

                                } else {

                                        assertCredentialCounts(1, 0);
                                }
                        }

                        System.out.println(
                                        "[SCENARIO PASSED] " + scenario);

                } finally {

                        releaseCredentialTransaction.countDown();
                }
        }

        // ========================================================
        // K. Command claiming acquires lock first
        // ========================================================

        @ParameterizedTest
        @EnumSource(ClaimFirstScenario.class)
        void shouldCommitClaimBeforeCredentialChange(
                        ClaimFirstScenario scenario) throws Exception {

                UUID commandId = createCommand();

                boolean rotate = scenario == ClaimFirstScenario.CLAIM_BEFORE_ROTATION;

                CountDownLatch claimHasNodeLock = new CountDownLatch(1);

                CountDownLatch releaseClaim = new CountDownLatch(1);

                CompletableFuture<Integer> claimBackend = new CompletableFuture<>();

                // Token generation occurs after the production
                // claiming service has locked and authenticated
                // the node and selected the command.

                doAnswer(invocation -> {

                        configureTimeouts();

                        claimBackend.complete(
                                        currentBackendPid());

                        claimHasNodeLock.countDown();

                        awaitLatch(
                                        releaseClaim,
                                        "Claim transaction was not released");

                        return invocation.callRealMethod();

                }).when(leaseTokenService).generate();

                Future<Optional<CommandClaimResponse>> claimFuture = executor.submit(this::claimOriginal);

                try {

                        awaitLatch(
                                        claimHasNodeLock,
                                        "Claim did not reach token generation");

                        Future<IssuedNodeCredential> credentialFuture = executor.submit(
                                        () -> transaction.execute(
                                                        status -> {

                                                                configureTimeouts();

                                                                return changeCredential(
                                                                                rotate);
                                                        }));

                        awaitDatabaseBlocking(
                                        claimBackend.get(
                                                        5,
                                                        TimeUnit.SECONDS));

                        assertFalse(
                                        credentialFuture.isDone());

                        // Credential change is blocked while
                        // the claim transaction holds the node lock.

                        assertCredentialState(
                                        originalCredential.credentialId(),
                                        true);

                        releaseClaim.countDown();

                        assertSuccessfulClaim(
                                        claimFuture.get(
                                                        20,
                                                        TimeUnit.SECONDS),
                                        commandId);

                        IssuedNodeCredential replacement = credentialFuture.get(
                                        20,
                                        TimeUnit.SECONDS);

                        // Restore normal token generation.

                        doCallRealMethod()
                                        .when(leaseTokenService)
                                        .generate();

                        assertCredentialState(
                                        originalCredential.credentialId(),
                                        false);

                        // A previously committed command remains
                        // allocated after the credential operation.

                        assertCommandState(
                                        commandId,
                                        "CLAIMED",
                                        1);

                        UUID nextCommand = createCommand();

                        assertThrows(
                                        AuthenticationException.class,
                                        this::claimOriginal);

                        assertCommandState(
                                        nextCommand,
                                        "PENDING",
                                        0);

                        if (rotate) {

                                assertNotNull(replacement);

                                assertCredentialCounts(2, 1);

                                assertCredentialState(
                                                replacement.credentialId(),
                                                true);

                                assertSuccessfulClaim(
                                                claim(replacement.rawCredential()),
                                                nextCommand);

                        } else {

                                assertCredentialCounts(1, 0);
                        }

                        System.out.println(
                                        "[SCENARIO PASSED] " + scenario);

                } finally {

                        releaseClaim.countDown();
                }
        }
}