package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultEligibilityIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Request helpers
    // ========================================================

    private CommandResultRequest outcomeRequest(
            ClaimedFixture fixture,
            boolean successful
    ) {

        return successful

                ? successRequest(fixture)

                : failedRequest(fixture);
    }

    // ========================================================
    // B. Successful acceptance assertions
    // ========================================================

    private void assertAccepted(
            ClaimedFixture fixture,
            boolean successful,
            Instant expectedCompletionTime
    ) {

        CommandResultResponse response =
                report(
                        fixture,
                        outcomeRequest(
                                fixture,
                                successful
                        )
                );

        CommandStatus expectedCommandStatus =
                successful

                        ? CommandStatus.SUCCEEDED

                        : CommandStatus.FAILED;

        CommandAttemptStatus expectedAttemptStatus =
                successful

                        ? CommandAttemptStatus.SUCCEEDED

                        : CommandAttemptStatus.FAILED;

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertTrue(
                        response.isNewlyAccepted()
                ),

                () -> assertFalse(
                        response.idempotentReplay()
                ),

                () -> assertEquals(
                        expectedCommandStatus,
                        response.commandStatus()
                ),

                () -> assertEquals(
                        expectedAttemptStatus,
                        response.attemptStatus()
                ),

                () -> assertEquals(
                        expectedCompletionTime,
                        response.finishedAt()
                ),

                () -> assertEquals(
                        expectedCommandStatus,
                        command.getStatus()
                ),

                () -> assertEquals(
                        expectedAttemptStatus,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        expectedCompletionTime,
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        expectedCompletionTime,
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(
                                fixture.commandId()
                        )
                )
        );
    }

    // ========================================================
    // C. Rejection and state preservation assertions
    // ========================================================

    private void assertRejectedWithoutMutation(
            ClaimedFixture fixture,
            boolean successful,
            CommandResultRejectionReason reason
    ) {

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        long originalAttemptCount =
                countAttempts(fixture.commandId());

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,

                        () -> report(
                                fixture,
                                outcomeRequest(
                                        fixture,
                                        successful
                                )
                        )
                );

        assertEquals(
                reason,
                exception.reason()
        );

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        originalCommand.getStatus(),
                        command.getStatus()
                ),

                () -> assertEquals(
                        originalCommand.getVersion(),
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalCommand.getUpdatedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalCommand.getCompletedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        originalCommand.getAttemptCount(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        originalAttempt.getStatus(),
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        originalAttempt.getVersion(),
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        originalAttempt.getUpdatedAt(),
                        attempt.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getFinishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getResult(),
                        attempt.getResult()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorCode(),
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorMessage(),
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        originalAttemptCount,
                        countAttempts(
                                fixture.commandId()
                        )
                )
        );
    }

    // ========================================================
    // D. Claim timestamp boundary — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptCompletionExactlyAtClaimTimestamp(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.claimedAt()
        );

        assertAccepted(
                fixture,
                successful,
                fixture.claimedAt()
        );
    }

    // ========================================================
    // E. Completion before claim — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectCompletionBeforeClaimTimestamp(
            boolean successful
    ) {

        // Create the node credential before the claim time.
        clock.advance(
                Duration.ofSeconds(5)
        );

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.claimedAt()
                        .minusNanos(1000)
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    // ========================================================
    // F. Immediately before lease expiry — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptCompletionImmediatelyBeforeLeaseExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        Instant completionTime =
                fixture.leaseExpiresAt()
                        .minusNanos(1000);

        clock.setTime(completionTime);

        assertAccepted(
                fixture,
                successful,
                completionTime
        );
    }

    // ========================================================
    // G. Exact lease expiry — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectCompletionExactlyAtLeaseExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt()
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .LEASE_EXPIRED
        );
    }

    // ========================================================
    // H. After lease expiry — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectCompletionAfterLeaseExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt()
                        .plusSeconds(1)
        );

        assertTrue(
                now().isBefore(
                        fixture.commandExpiresAt()
                )
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .LEASE_EXPIRED
        );
    }

    // ========================================================
    // I. Exact command expiry — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectCompletionExactlyAtCommandExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt()
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .COMMAND_EXPIRED
        );
    }

    // ========================================================
    // J. After command expiry — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectCompletionAfterCommandExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .COMMAND_EXPIRED
        );
    }

    // ========================================================
    // K. Microsecond normalization — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptLastNanosecondBeforeLeaseExpiry(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        Instant rawServerTime =
                fixture.leaseExpiresAt()
                        .minusNanos(1);

        Instant normalizedServerTime =
                fixture.leaseExpiresAt()
                        .minusNanos(1000);

        clock.setTime(rawServerTime);

        assertAccepted(
                fixture,
                successful,
                normalizedServerTime
        );
    }

    // ========================================================
    // L. Historical execution attempt — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectResultForNonCurrentAttempt(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        // Prepare a historical-attempt fixture by advancing
        // the command's current attempt counter.
        //
        // This intentionally isolates the stale-attempt
        // authorization check from retry scheduling.

        inTransaction(() -> {

            int changedRows = jdbc.update(
                    """
                    UPDATE commands
                    SET attempt_count = attempt_count + 1,
                        version = version + 1
                    WHERE id = ?
                      AND status = 'CLAIMED'
                      AND attempt_count < max_attempts
                    """,
                    fixture.commandId()
            );

            assertEquals(
                    1,
                    changedRows
            );

            return null;
        });

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt historicalAttempt =
                loadAttempt(fixture.attemptId());

        assertTrue(
                historicalAttempt.getAttemptNumber()
                        < command.getAttemptCount()
        );

        clock.advance(
                Duration.ofSeconds(5)
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .STALE_ATTEMPT
        );
    }

    // ========================================================
    // M. Recovery after rejected submission — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptValidResultAfterInvalidCompletionTime(
            boolean successful
    ) {

        clock.advance(
                Duration.ofSeconds(5)
        );

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.claimedAt()
                        .minusNanos(1000)
        );

        assertRejectedWithoutMutation(
                fixture,
                successful,
                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );

        Instant validCompletionTime =
                fixture.claimedAt()
                        .plusSeconds(5);

        clock.setTime(validCompletionTime);

        assertAccepted(
                fixture,
                successful,
                validCompletionTime
        );
    }
}