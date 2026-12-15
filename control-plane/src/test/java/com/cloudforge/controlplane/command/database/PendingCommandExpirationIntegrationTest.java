package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.entity.Command;

import com.cloudforge.controlplane.command.service.CommandRecoveryCandidateService;
import com.cloudforge.controlplane.command.service.CommandRecoveryTransaction;
import com.cloudforge.controlplane.command.service.PendingCommandExpirationTransaction;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;
import com.cloudforge.controlplane.command.service.CommandClaimService;

import java.util.Optional;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.time.Duration;

import java.util.List;
import java.util.UUID;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class PendingCommandExpirationIntegrationTest
        extends CommandResultDatabaseTestSupport {

    @Autowired
    private PendingCommandExpirationTransaction expiration;

    @Autowired
    private CommandRecoveryTransaction recovery;

    @Autowired
    private CommandRecoveryCandidateService candidateService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private CommandClaimService claimService;

    @MockitoSpyBean
    private CommandLifecycleCoordinator coordinatorSpy;

    // ========================================================
    // A. Ownership and database infrastructure
    // ========================================================

    @Test
    void shouldResolveActualCommandOwnership() {

        UUID commandId = createCommand(primaryNode);

        assertEquals(
                primaryNode.nodeId(),
                inTransaction(() ->
                        commands.findNodeIdByCommandId(
                                commandId
                        ).orElseThrow()
                )
        );
    }

    @Test
    void shouldReturnNotFoundForUnknownCommand() {

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                expiration.expirePendingCommand(
                        UUID.randomUUID()
                )
        );
    }

    // ========================================================
    // B. Pending command expiration boundaries
    // ========================================================

    @Test
    void shouldExpireNeverExecutedCommandAtDeadline() {

        UUID commandId = createCommand(primaryNode);

        Instant deadline =
                loadCommand(commandId).getExpiresAt();

        clock.setTime(deadline);

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(commandId)
        );

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertEquals(
                deadline,
                command.getCompletedAt()
        );

        assertEquals(0, command.getAttemptCount());

        assertEquals(0L, countAttempts(commandId));
    }

    @Test
    void shouldPreservePendingCommandBeforeDeadline() {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(
                original.getExpiresAt().minusNanos(1000)
        );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(commandId)
        );

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(
                original.getVersion(),
                command.getVersion()
        );

        assertNull(command.getCompletedAt());
    }

    @Test
    void shouldExpireCommandAfterDeadline() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId)
                        .getExpiresAt()
                        .plusSeconds(60)
        );

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(commandId)
        );

        assertEquals(
                CommandStatus.EXPIRED,
                loadCommand(commandId).getStatus()
        );

        assertEquals(
                clock.instant(),
                loadCommand(commandId).getCompletedAt()
        );
    }

    @Test
    void shouldIncrementCommandVersionExactlyOnce() {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(original.getExpiresAt());

        expiration.expirePendingCommand(commandId);

        assertEquals(
                original.getVersion() + 1,
                loadCommand(commandId).getVersion()
        );
    }

    @Test
    void shouldPreserveCommandPayloadAndOriginalDeadline() {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(original.getExpiresAt());

        expiration.expirePendingCommand(commandId);

        var expired = loadCommand(commandId);

        assertAll(

                () -> assertEquals(
                        original.getPayload(),
                        expired.getPayload()
                ),

                () -> assertEquals(
                        original.getExpiresAt(),
                        expired.getExpiresAt()
                ),

                () -> assertEquals(
                        original.getInitialAvailableAt(),
                        expired.getInitialAvailableAt()
                ),

                () -> assertEquals(
                        original.getMaxAttempts(),
                        expired.getMaxAttempts()
                ),

                () -> assertEquals(
                        original.getIdempotencyKey(),
                        expired.getIdempotencyKey()
                )
        );
    }

    @Test
    void shouldExpireSameCommandOnlyOnce() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(commandId)
        );

        var original = loadCommand(commandId);

        clock.advance(Duration.ofSeconds(10));

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(commandId)
        );

        var expired = loadCommand(commandId);

        assertEquals(
                original.getVersion(),
                expired.getVersion()
        );

        assertEquals(
                original.getCompletedAt(),
                expired.getCompletedAt()
        );
    }

    // ========================================================
    // C. Candidate discovery
    // ========================================================

    @Test
    void shouldDiscoverPendingCommandAtExactDeadline() {

        UUID commandId = createCommand(primaryNode);

        Instant deadline =
                loadCommand(commandId).getExpiresAt();

        assertFalse(
                candidateService
                        .findExpiredPendingCommandCandidates(
                                deadline.minusNanos(1000),
                                1000
                        )
                        .contains(commandId)
        );

        assertTrue(
                candidateService
                        .findExpiredPendingCommandCandidates(
                                deadline,
                                1000
                        )
                        .contains(commandId)
        );
    }

    @Test
    void shouldRemoveExpiredCommandFromCandidateSelection() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        assertTrue(
                candidateService
                        .findExpiredPendingCommandCandidates(
                                clock.instant(),
                                1000
                        )
                        .contains(commandId)
        );

        expiration.expirePendingCommand(commandId);

        assertFalse(
                candidateService
                        .findExpiredPendingCommandCandidates(
                                clock.instant(),
                                1000
                        )
                        .contains(commandId)
        );
    }

    // ========================================================
    // D. Non-pending command protection
    // ========================================================

    @Test
    void shouldNotExpireClaimedCommand() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.commandExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(
                        fixture.commandId()
                )
        );

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(fixture.commandId())
                        .getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(fixture.attemptId())
                        .getStatus()
        );
    }

    @Test
    void shouldPreservePreviouslySucceededCommand() {

        var fixture = createClaimedCommand();

        clock.advance(Duration.ofSeconds(1));

        report(fixture, successRequest(fixture));

        var original =
                loadCommand(fixture.commandId());

        clock.setTime(fixture.commandExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(
                        fixture.commandId()
                )
        );

        var command = loadCommand(fixture.commandId());

        assertEquals(
                CommandStatus.SUCCEEDED,
                command.getStatus()
        );

        assertEquals(
                original.getVersion(),
                command.getVersion()
        );
    }

    @Test
    void shouldPreservePreviouslyFailedCommand() {

        var fixture = createClaimedCommand();

        clock.advance(Duration.ofSeconds(1));

        report(fixture, failedRequest(fixture));

        var original =
                loadCommand(fixture.commandId());

        clock.setTime(fixture.commandExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(
                        fixture.commandId()
                )
        );

        var command = loadCommand(fixture.commandId());

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus()
        );

        assertEquals(
                original.getVersion(),
                command.getVersion()
        );
    }

    // ========================================================
    // E. Pending retry expiration
    // ========================================================

    @Test
    void shouldExpirePendingRetryWithoutDeletingHistory() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()
                )
        );

        var historicalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(fixture.commandExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(
                        fixture.commandId()
                )
        );

        var command =
                loadCommand(fixture.commandId());

        var attempt =
                loadAttempt(fixture.attemptId());

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                historicalAttempt.getVersion(),
                attempt.getVersion()
        );

        assertEquals(
                historicalAttempt.getFinishedAt(),
                attempt.getFinishedAt()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                1L,
                countAttempts(fixture.commandId())
        );
    }

    // ========================================================
    // F. Claim query and attempt budget enforcement
    // ========================================================

    @Test
    void shouldAllowClaimImmediatelyBeforeDeadline() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId)
                        .getExpiresAt()
                        .minusNanos(1000)
        );

        assertEquals(
                commandId,
                inTransaction(() -> {

                    nodes.findByIdForUpdate(
                            primaryNode.nodeId()
                    ).orElseThrow();

                    return commands
                            .findNextClaimableCommandIdForUpdate(
                                    primaryNode.nodeId(),
                                    clock.instant(),
                                    true
                            )
                            .orElseThrow();
                })
        );
    }

    @Test
    void shouldExcludeCommandFromClaimQueryAtDeadline() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        assertTrue(
                inTransaction(() -> {

                    nodes.findByIdForUpdate(
                            primaryNode.nodeId()
                    ).orElseThrow();

                    return commands
                            .findNextClaimableCommandIdForUpdate(
                                    primaryNode.nodeId(),
                                    clock.instant(),
                                    true
                            )
                            .isEmpty();
                })
        );
    }

    @Test
    void shouldExcludeExpiredCommandFromClaimQuery() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        expiration.expirePendingCommand(commandId);

        assertTrue(
                inTransaction(() -> {

                    nodes.findByIdForUpdate(
                            primaryNode.nodeId()
                    ).orElseThrow();

                    return commands
                            .findNextClaimableCommandIdForUpdate(
                                    primaryNode.nodeId(),
                                    clock.instant(),
                                    true
                            )
                            .isEmpty();
                })
        );
    }

    @Test
    void shouldRejectPendingStateWithExhaustedBudget() {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        // PostgreSQL must reject a PENDING command whose
        // attempt count has reached the maximum.

        assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> inTransaction(() -> {

                    jdbc.update(
                            """
                            UPDATE commands
                            SET attempt_count = max_attempts
                            WHERE id = ?
                            """,
                            commandId
                    );

                    return null;
                })
        );

        var restored = loadCommand(commandId);

        assertEquals(
                CommandStatus.PENDING,
                restored.getStatus()
        );

        assertEquals(
                original.getAttemptCount(),
                restored.getAttemptCount()
        );

        assertTrue(restored.hasRemainingAttempts());
    }

    // ========================================================
    // G. Concurrent expiration
    // ========================================================

    @Test
    void shouldExpireCommandOnlyOnceConcurrently()
            throws Exception {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(original.getExpiresAt());

        var executor = Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var start = new CountDownLatch(1);

        try {

            Callable<CommandRecoveryOutcome> operation =
                    () -> {

                        ready.countDown();

                        if (!start.await(
                                10,
                                TimeUnit.SECONDS
                        )) {

                            throw new IllegalStateException(
                                    "Expiration start timed out"
                            );
                        }

                        return expiration.expirePendingCommand(
                                commandId
                        );
                    };

            var first = executor.submit(operation);

            var second = executor.submit(operation);

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            List<CommandRecoveryOutcome> outcomes =
                    List.of(
                            first.get(30, TimeUnit.SECONDS),
                            second.get(30, TimeUnit.SECONDS)
                    );

            assertEquals(
                    1L,
                    outcomes.stream()
                            .filter(outcome ->
                                    outcome ==
                                    CommandRecoveryOutcome.COMMAND_EXPIRED
                            )
                            .count(),
                    "Expected one expiration: " + outcomes
            );

            assertEquals(
                    1L,
                    outcomes.stream()
                            .filter(outcome ->
                                    outcome ==
                                    CommandRecoveryOutcome.UNCHANGED
                            )
                            .count(),
                    "Expected one unchanged outcome: " + outcomes
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }

        var expired = loadCommand(commandId);

        assertEquals(
                CommandStatus.EXPIRED,
                expired.getStatus()
        );

        assertEquals(
                original.getVersion() + 1,
                expired.getVersion()
        );

        assertEquals(0L, countAttempts(commandId));
    }

    // ========================================================
    // H. Production transaction rollback
    // ========================================================

    private static final class ForcedExpirationException
            extends RuntimeException {
    }

    @Test
    void shouldRollbackProductionExpirationAfterFlush() {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(original.getExpiresAt());

        doAnswer(invocation -> {

            invocation.callRealMethod();

            entityManager.flush();

            assertEquals(
                    "EXPIRED",
                    jdbc.queryForObject(
                            """
                            SELECT status
                            FROM commands
                            WHERE id = ?
                            """,
                            String.class,
                            commandId
                    )
            );

            throw new ForcedExpirationException();

        }).when(coordinatorSpy)
                .expirePending(
                        any(Command.class),
                        any(Instant.class)
                );

        assertThrows(
                ForcedExpirationException.class,
                () -> expiration.expirePendingCommand(
                        commandId
                )
        );

        var restored = loadCommand(commandId);

        assertEquals(
                CommandStatus.PENDING,
                restored.getStatus()
        );

        assertEquals(
                original.getVersion(),
                restored.getVersion()
        );

        assertEquals(
                original.getUpdatedAt(),
                restored.getUpdatedAt()
        );

        assertNull(restored.getCompletedAt());
    }

    @Test
    void shouldExpireSuccessfullyAfterPreviousRollback() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        doThrow(new ForcedExpirationException())
                .doCallRealMethod()
                .when(coordinatorSpy)
                .expirePending(
                        any(Command.class),
                        any(Instant.class)
                );

        assertThrows(
                ForcedExpirationException.class,
                () -> expiration.expirePendingCommand(
                        commandId
                )
        );

        assertEquals(
                CommandStatus.PENDING,
                loadCommand(commandId).getStatus()
        );

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(commandId)
        );

        assertEquals(
                CommandStatus.EXPIRED,
                loadCommand(commandId).getStatus()
        );
    }

        // ========================================================
    // I. Claim-versus-expiration concurrency
    // ========================================================

    @Test
    void shouldAllowConcurrentClaimBeforeDeadline()
            throws Exception {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        var result = raceClaimAgainstExpiration(
                commandId
        );

        assertTrue(result.claim().isPresent());

        assertEquals(
                commandId,
                result.claim().orElseThrow().commandId()
        );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                result.expiration()
        );

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertEquals(
                original.getVersion() + 1,
                command.getVersion()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(1L, countAttempts(commandId));
    }

    @Test
    void shouldPreventConcurrentClaimAtDeadline()
            throws Exception {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        clock.setTime(original.getExpiresAt());

        // Refresh the fixture node heartbeat timestamp
        // so node health does not mask deadline behavior.

        refreshFixtureHeartbeat();

        var result = raceClaimAgainstExpiration(
                commandId
        );

        assertTrue(result.claim().isEmpty());

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                result.expiration()
        );

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertEquals(
                original.getVersion() + 1,
                command.getVersion()
        );

        assertEquals(0, command.getAttemptCount());

        assertEquals(0L, countAttempts(commandId));

        assertEquals(
                original.getExpiresAt(),
                command.getCompletedAt()
        );
    }

    @Test
    void shouldPreserveClaimedCommandAtDeadline() {

        UUID commandId = createCommand(primaryNode);

        var response = claimForPrimaryNode()
                .orElseThrow();

        assertEquals(
                commandId,
                response.commandId()
        );

        var originalCommand =
                loadCommand(commandId);

        var originalAttempt =
                loadAttempt(response.attemptId());

        clock.setTime(
                originalCommand.getExpiresAt()
        );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                expiration.expirePendingCommand(
                        commandId
                )
        );

        var command = loadCommand(commandId);

        var attempt =
                loadAttempt(response.attemptId());

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                attempt.getStatus()
        );

        assertEquals(
                originalCommand.getVersion(),
                command.getVersion()
        );

        assertEquals(
                originalAttempt.getVersion(),
                attempt.getVersion()
        );

        assertEquals(1L, countAttempts(commandId));
    }

    // ========================================================
    // J. Concurrent operation helpers
    // ========================================================

    private record ClaimExpirationRaceResult(
            Optional<CommandClaimResponse> claim,
            CommandRecoveryOutcome expiration
    ) {
    }

    private Optional<CommandClaimResponse>
            claimForPrimaryNode() {

        return claimService.claim(
                primaryNode.nodeId(),
                primaryNode.rawCredential(),
                new CommandClaimRequest(
                        primaryNode.registrationEpoch()
                )
        );
    }

    private ClaimExpirationRaceResult
            raceClaimAgainstExpiration(
                    UUID commandId
            ) throws Exception {

        var executor =
                Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var start = new CountDownLatch(1);

        try {

            var claimFuture = executor.submit(() -> {

                awaitRaceStart(ready, start);

                return claimForPrimaryNode();
            });

            var expirationFuture =
                    executor.submit(() -> {

                        awaitRaceStart(ready, start);

                        return expiration.expirePendingCommand(
                                commandId
                        );
                    });

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Workers did not become ready"
            );

            start.countDown();

            return new ClaimExpirationRaceResult(

                    claimFuture.get(
                            30,
                            TimeUnit.SECONDS
                    ),

                    expirationFuture.get(
                            30,
                            TimeUnit.SECONDS
                    )
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    private static void awaitRaceStart(
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {

        ready.countDown();

        if (!start.await(
                10,
                TimeUnit.SECONDS
        )) {

            throw new IllegalStateException(
                    "Concurrent operation start timed out"
            );
        }
    }

    private void refreshFixtureHeartbeat() {

        inTransaction(() -> {

            nodes.findByIdForUpdate(
                    primaryNode.nodeId()
            ).orElseThrow();

            assertEquals(
                    1,
                    jdbc.update(
                            """
                            UPDATE nodes
                            SET last_heartbeat_at = ?
                            WHERE id = ?
                            """,
                            java.sql.Timestamp.from(
                                    clock.instant()
                            ),
                            primaryNode.nodeId()
                    )
            );

            return null;
        });
    }
}