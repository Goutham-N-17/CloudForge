package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;
import com.cloudforge.controlplane.command.domain.CommandRetrySchedulingPolicy;

import com.cloudforge.controlplane.command.entity.Command;

import com.cloudforge.controlplane.command.service.CommandRecoveryTransaction;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandRecoveryRollbackIntegrationTest
        extends CommandResultDatabaseTestSupport {

    @Autowired
    private CommandRecoveryTransaction recovery;

    @Autowired
    private EntityManager entityManager;

    @MockitoSpyBean
    private CommandRetrySchedulingPolicy retrySchedulingPolicy;

    // ========================================================
    // A. Controlled failure
    // ========================================================

    private static final class ForcedRecoveryException
            extends RuntimeException {

        private ForcedRecoveryException() {

            super("Controlled recovery rollback");
        }
    }

    // ========================================================
    // B. Production transaction rollback
    // ========================================================

    @Test
    void shouldRollbackWhenRetrySchedulingFails() {

        var fixture = createClaimedCommand();

        var originalCommand =
                loadCommand(fixture.commandId());

        var originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(fixture.leaseExpiresAt());

        doAnswer(invocation -> {

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            Command command = invocation.getArgument(0);

            assertEquals(
                    CommandStatus.RECONCILING,
                    command.getStatus()
            );

            throw new ForcedRecoveryException();

        }).when(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        any(Command.class),
                        any(Instant.class)
                );

        assertThrows(
                ForcedRecoveryException.class,
                () -> recovery.recoverExpiredLease(
                        fixture.attemptId()
                )
        );

        assertOriginalState(
                fixture,
                originalCommand.getVersion(),
                originalAttempt.getVersion()
        );
    }

    @Test
    void shouldRollbackAfterRetrySchedulingAndFlush() {

        var fixture = createClaimedCommand();

        var originalCommand =
                loadCommand(fixture.commandId());

        var originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(fixture.leaseExpiresAt());

        doAnswer(invocation -> {

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            CommandRecoveryOutcome outcome =
                    (CommandRecoveryOutcome)
                            invocation.callRealMethod();

            assertEquals(
                    CommandRecoveryOutcome.RETRY_SCHEDULED,
                    outcome
            );

            // Force SQL updates before injecting failure.

            entityManager.flush();

            assertEquals(
                    "PENDING",
                    jdbc.queryForObject(
                            """
                            SELECT status
                            FROM commands
                            WHERE id = ?
                            """,
                            String.class,
                            fixture.commandId()
                    )
            );

            assertEquals(
                    "LEASE_EXPIRED",
                    jdbc.queryForObject(
                            """
                            SELECT status
                            FROM command_attempts
                            WHERE id = ?
                            """,
                            String.class,
                            fixture.attemptId()
                    )
            );

            throw new ForcedRecoveryException();

        }).when(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        any(Command.class),
                        any(Instant.class)
                );

        assertThrows(
                ForcedRecoveryException.class,
                () -> recovery.recoverExpiredLease(
                        fixture.attemptId()
                )
        );

        assertOriginalState(
                fixture,
                originalCommand.getVersion(),
                originalAttempt.getVersion()
        );

        var restoredCommand =
                loadCommand(fixture.commandId());

        var restoredAttempt =
                loadAttempt(fixture.attemptId());

        assertEquals(
                originalCommand.getAvailableAt(),
                restoredCommand.getAvailableAt()
        );

        assertEquals(
                originalCommand.getUpdatedAt(),
                restoredCommand.getUpdatedAt()
        );

        assertEquals(
                originalAttempt.getUpdatedAt(),
                restoredAttempt.getUpdatedAt()
        );
    }

    // ========================================================
    // C. Recovery after a failed transaction
    // ========================================================

    @Test
    void shouldSuccessfullyRecoverAfterPreviousRollback() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        doThrow(new ForcedRecoveryException())
                .doCallRealMethod()
                .when(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        any(Command.class),
                        any(Instant.class)
                );

        // First invocation fails and rolls back.

        assertThrows(
                ForcedRecoveryException.class,
                () -> recovery.recoverExpiredLease(
                        fixture.attemptId()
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

        // Second invocation executes normally.

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()
                )
        );

        var command = loadCommand(
                fixture.commandId()
        );

        var attempt = loadAttempt(
                fixture.attemptId()
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                fixture.leaseExpiresAt().plusSeconds(2),
                command.getAvailableAt()
        );

        assertEquals(
                1,
                command.getAttemptCount()
        );

        assertEquals(
                1L,
                countAttempts(fixture.commandId())
        );

        verify(retrySchedulingPolicy, times(2))
                .scheduleAfterLeaseExpiration(
                        any(Command.class),
                        any(Instant.class)
                );
    }

    // ========================================================
    // D. Rollback assertion helper
    // ========================================================

    private void assertOriginalState(
            ClaimedFixture fixture,
            long originalCommandVersion,
            long originalAttemptVersion
    ) {

        var command = loadCommand(
                fixture.commandId()
        );

        var attempt = loadAttempt(
                fixture.attemptId()
        );

        assertAll(

                () -> assertEquals(
                        CommandStatus.CLAIMED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        originalCommandVersion,
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalAttemptVersion,
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        1,
                        command.getAttemptCount()
                ),

                () -> assertNull(
                        command.getCompletedAt()
                ),

                () -> assertNull(
                        attempt.getFinishedAt()
                ),

                () -> assertNull(
                        attempt.getErrorCode()
                ),

                () -> assertNull(
                        attempt.getErrorMessage()
                ),

                () -> assertNull(
                        attempt.getResult()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }
}