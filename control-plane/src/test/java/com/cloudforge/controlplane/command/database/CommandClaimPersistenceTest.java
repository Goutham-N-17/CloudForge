package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.exception.CommandClaimException;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.security.CommandLeaseToken;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.command.service.CommandCreationService;
import com.cloudforge.controlplane.command.service.CommandClaimService;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.cloudforge.controlplane.security.SecretGenerator;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandClaimPersistenceTest {

        // ========================================================
        // A. Production dependencies
        // ========================================================

        @Autowired
        private CommandCreationService creationService;

        @Autowired
        private CommandClaimService claimService;

        @Autowired
        private CommandRepository commands;

        @Autowired
        private CommandAttemptRepository attempts;

        @Autowired
        private NodeRepository nodes;

        @Autowired
        private NodeCredentialService credentialService;

        @Autowired
        private SecretGenerator secretGenerator;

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
        // B. Test fixture state
        // ========================================================

        private TransactionTemplate transaction;

        private UUID nodeId;

        private String rawCredential;

        private long registrationEpoch;

        private boolean testDatabaseVerified;

        // ========================================================
        // C. Test infrastructure
        // ========================================================

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                testDatabaseVerified = true;

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());

                transaction = new TransactionTemplate(transactionManager);

                transaction.setPropagationBehavior(
                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(
                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(20);

                nodeId = UUID.randomUUID();

                createAuthenticatedNode();
        }

        private <T> T inTransaction(
                        Supplier<T> operation) {

                return transaction.execute(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        jdbc.execute(
                                        "SET LOCAL statement_timeout = '15s'");

                        return operation.get();
                });
        }

        private Instant now() {

                return clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);
        }

        // ========================================================
        // D. Authenticated node fixture
        // ========================================================

        private void createAuthenticatedNode() {

                rawCredential = inTransaction(() -> {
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
                                        "command-claim-persistence-" + nodeId,
                                        fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        // Initial credentials must be issued while
                        // the node remains in REGISTERING state.

                        var issued = credentialService.issueInitialCredential(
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

                        return issued.rawCredential();
                });

                assertNotNull(rawCredential);

                assertTrue(registrationEpoch > 0);
        }

        // ========================================================
        // E. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() {

                if (!testDatabaseVerified
                                || transaction == null
                                || nodeId == null) {

                        return;
                }

                inTransaction(() -> {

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

                        return null;
                });

                rawCredential = null;
        }

        // ========================================================
        // F. Command creation and assertion helpers
        // ========================================================

        private UUID createCommand() {

                CommandCreationRequest request = CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode()
                                                .put(
                                                                "message",
                                                                "Claim persistence test"),
                                UUID.randomUUID());

                return creationService.create(request)
                                .commandId();
        }

        private CommandClaimRequest claimRequest() {

                return new CommandClaimRequest(
                                registrationEpoch);
        }

        private CommandClaimResponse claimCommand() {

                return claimService.claim(
                                nodeId,
                                rawCredential,
                                claimRequest()).orElseThrow();
        }

        private Command loadCommand(UUID commandId) {

                return inTransaction(
                                () -> commands.findById(commandId)
                                                .orElseThrow());
        }

        private CommandAttempt loadAttempt(UUID attemptId) {

                return inTransaction(
                                () -> attempts.findById(attemptId)
                                                .orElseThrow());
        }

        private long countAttempts(UUID commandId) {

                return jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM command_attempts
                                                WHERE command_id = ?
                                                """,
                                Long.class,
                                commandId);
        }

        private void assertPendingWithoutAttempts(
                        UUID commandId) {

                Command command = loadCommand(commandId);

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(
                                0,
                                command.getAttemptCount());

                assertEquals(
                                0L,
                                countAttempts(commandId));
        }

        // ========================================================
        // G. Successful authenticated allocation
        // ========================================================

        @Test
        void shouldAllocateCommandUsingRealNodeCredential() {

                UUID commandId = createCommand();

                CommandClaimResponse response = claimCommand();

                assertEquals(
                                commandId,
                                response.commandId());

                assertEquals(
                                nodeId,
                                response.nodeId());

                assertEquals(
                                registrationEpoch,
                                response.registrationEpoch());

                assertEquals(
                                CommandType.NO_OP,
                                response.commandType());

                assertEquals(
                                1,
                                response.attemptNumber());

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());
        }

        @Test
        void shouldPersistClaimedCommandState() {

                UUID commandId = createCommand();

                claimCommand();

                Command persisted = loadCommand(commandId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                persisted.getStatus());

                assertEquals(
                                1,
                                persisted.getAttemptCount());

                assertNull(
                                persisted.getCompletedAt());
        }

        @Test
        void shouldPersistExecutionAttempt() {

                UUID commandId = createCommand();

                CommandClaimResponse response = claimCommand();

                CommandAttempt attempt = loadAttempt(response.attemptId());

                assertEquals(
                                commandId,
                                attempt.getCommandId());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertEquals(
                                registrationEpoch,
                                attempt.getRegistrationEpoch());

                assertEquals(
                                response.attemptNumber(),
                                attempt.getAttemptNumber());

                assertEquals(
                                response.claimedAt(),
                                attempt.getClaimedAt());

                assertEquals(
                                response.leaseExpiresAt(),
                                attempt.getLeaseExpiresAt());

                assertEquals(
                                1L,
                                countAttempts(commandId));
        }

        @Test
        void shouldPersistOnlyExecutionLeaseHash() {

                createCommand();

                CommandClaimResponse response = claimCommand();

                CommandAttempt attempt = loadAttempt(response.attemptId());

                assertEquals(
                                64,
                                attempt.getLeaseTokenHash().length());

                assertFalse(
                                response.leaseToken().equals(
                                                attempt.getLeaseTokenHash()));

                assertTrue(
                                leaseTokenService.matches(
                                                response.leaseToken(),
                                                attempt.getLeaseTokenHash()));
        }

        // ========================================================
        // H. Repeated polling
        // ========================================================

        @Test
        void shouldNotAllocateSameCommandTwice() {

                UUID commandId = createCommand();

                claimCommand();

                assertTrue(
                                claimService.claim(
                                                nodeId,
                                                rawCredential,
                                                claimRequest()).isEmpty());

                assertEquals(
                                1,
                                loadCommand(commandId)
                                                .getAttemptCount());

                assertEquals(
                                1L,
                                countAttempts(commandId));
        }

        @Test
        void shouldReturnEmptyForAuthenticatedEmptyQueue() {

                assertTrue(
                                claimService.claim(
                                                nodeId,
                                                rawCredential,
                                                claimRequest()).isEmpty());

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());
        }

        // ========================================================
        // I. Authentication and epoch rejection
        // ========================================================

        @Test
        void shouldRejectUnknownCredentialWithoutAllocation() {

                UUID commandId = createCommand();

                String unknownCredential = secretGenerator.generateSecret();

                AuthenticationException exception = assertThrows(
                                AuthenticationException.class,
                                () -> claimService.claim(
                                                nodeId,
                                                unknownCredential,
                                                claimRequest()));

                assertEquals(
                                AuthenticationException.Reason.INVALID_CREDENTIAL,
                                exception.getReason());

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectIncorrectRegistrationEpoch() {

                UUID commandId = createCommand();

                CommandClaimRequest invalidRequest = new CommandClaimRequest(
                                registrationEpoch + 1L);

                CommandClaimException exception = assertThrows(
                                CommandClaimException.class,
                                () -> claimService.claim(
                                                nodeId,
                                                rawCredential,
                                                invalidRequest));

                assertEquals(
                                CommandClaimException.Reason.REGISTRATION_EPOCH_MISMATCH,
                                exception.getReason());

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldRejectRevokedCredential() {

                UUID commandId = createCommand();

                credentialService.revokeCredential(
                                nodeId,
                                "Command claiming integration test");

                assertThrows(
                                AuthenticationException.class,
                                () -> claimService.claim(
                                                nodeId,
                                                rawCredential,
                                                claimRequest()));

                assertPendingWithoutAttempts(commandId);
        }

        // ========================================================
        // J. Controlled post-flush failure
        // ========================================================

        private static final class ForcedCommitFailure
                        extends RuntimeException {

                private static final long serialVersionUID = 1L;

                private ForcedCommitFailure() {

                        super("Controlled test failure before commit");
                }
        }

        private AtomicBoolean installCommitFailure(
                        UUID commandId) {

                AtomicBoolean observedFlushedState = new AtomicBoolean(false);

                doAnswer(invocation -> {

                        CommandLeaseToken token = (CommandLeaseToken) invocation.callRealMethod();

                        assertTrue(
                                        TransactionSynchronizationManager
                                                        .isActualTransactionActive());

                        TransactionSynchronizationManager
                                        .registerSynchronization(

                                                        new TransactionSynchronization() {

                                                                @Override
                                                                public void beforeCommit(
                                                                                boolean readOnly) {

                                                                        // The production claim method
                                                                        // has already explicitly flushed.

                                                                        String status = jdbc.queryForObject(
                                                                                        """
                                                                                                        SELECT status
                                                                                                        FROM commands
                                                                                                        WHERE id = ?
                                                                                                        """,
                                                                                        String.class,
                                                                                        commandId);

                                                                        assertEquals(
                                                                                        "CLAIMED",
                                                                                        status);

                                                                        assertEquals(
                                                                                        1L,
                                                                                        countAttempts(commandId));

                                                                        observedFlushedState.set(true);

                                                                        throw new ForcedCommitFailure();
                                                                }
                                                        });

                        return token;

                }).when(leaseTokenService).generate();

                return observedFlushedState;
        }

        @Test
        void shouldRollbackCommandAndAttemptAfterFlush() {

                UUID commandId = createCommand();

                AtomicBoolean observedFlushedState = installCommitFailure(commandId);

                assertThrows(
                                ForcedCommitFailure.class,
                                this::claimCommand);

                assertTrue(
                                observedFlushedState.get(),
                                "Both SQL changes must exist before rollback");

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());

                // These reads execute after the failed
                // production transaction has rolled back.

                assertPendingWithoutAttempts(commandId);
        }

        @Test
        void shouldAllowSuccessfulClaimAfterRollback() {

                UUID commandId = createCommand();

                AtomicBoolean observedFlushedState = installCommitFailure(commandId);

                assertThrows(
                                ForcedCommitFailure.class,
                                this::claimCommand);

                assertTrue(
                                observedFlushedState.get());

                assertPendingWithoutAttempts(commandId);

                // Restore normal production token generation.

                doCallRealMethod()
                                .when(leaseTokenService)
                                .generate();

                CommandClaimResponse response = claimCommand();

                assertEquals(
                                commandId,
                                response.commandId());

                assertEquals(
                                1,
                                response.attemptNumber());

                assertEquals(
                                CommandStatus.CLAIMED,
                                loadCommand(commandId).getStatus());

                assertEquals(
                                1L,
                                countAttempts(commandId));
        }
}