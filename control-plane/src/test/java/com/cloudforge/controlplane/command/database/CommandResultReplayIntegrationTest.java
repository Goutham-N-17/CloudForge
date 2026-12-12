package com.cloudforge.controlplane.command.database;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.junit.jupiter.api.Test;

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
class CommandResultReplayIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Test constants
    // ========================================================

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    // ========================================================
    // B. Submission helpers
    // ========================================================

    private CommandResultRequest outcomeRequest(
            ClaimedFixture fixture,
            boolean successful
    ) {

        return successful
                ? successRequest(fixture)
                : failedRequest(fixture);
    }

    private CommandResultResponse acceptFirstResult(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) {

        clock.advance(Duration.ofSeconds(5));

        CommandResultResponse response =
                report(fixture, request);

        assertTrue(response.isNewlyAccepted());

        assertFalse(response.idempotentReplay());

        return response;
    }

    // ========================================================
    // C. Assertion helpers
    // ========================================================

    private static void assertReplay(
            CommandResultResponse original,
            CommandResultResponse replay
    ) {

        CommandResultResponse expected =
                new CommandResultResponse(
                        original.commandId(),
                        original.attemptId(),
                        original.nodeId(),
                        original.registrationEpoch(),
                        original.commandStatus(),
                        original.attemptStatus(),
                        original.attemptNumber(),
                        original.finishedAt(),
                        true
                );

        assertAll(
                () -> assertEquals(
                        expected,
                        replay
                ),

                () -> assertTrue(
                        replay.idempotentReplay()
                ),

                () -> assertFalse(
                        replay.isNewlyAccepted()
                )
        );
    }

    private void assertConflict(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> report(fixture, request)
                );

        assertEquals(
                CommandResultRejectionReason.RESULT_MISMATCH,
                exception.reason()
        );
    }

    private void assertPersistedStateUnchanged(
            ClaimedFixture fixture,
            Command originalCommand,
            CommandAttempt originalAttempt
    ) {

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
                        originalCommand.getCompletedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        originalCommand.getUpdatedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalCommand.getAttemptCount(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        originalCommand.getAvailableAt(),
                        command.getAvailableAt()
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
                        originalAttempt.getFinishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getUpdatedAt(),
                        attempt.getUpdatedAt()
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
                        originalAttempt.getLeaseTokenHash(),
                        attempt.getLeaseTokenHash()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    // ========================================================
    // D. Successful and failed replay — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnOriginalAcknowledgementForIdenticalResult(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest originalRequest =
                outcomeRequest(fixture, successful);

        CommandResultResponse original =
                acceptFirstResult(fixture, originalRequest);

        CommandResultRequest repeatedRequest =
                outcomeRequest(fixture, successful);

        assertNotSame(
                originalRequest,
                repeatedRequest
        );

        CommandResultResponse replay =
                report(fixture, repeatedRequest);

        assertReplay(original, replay);
    }

    // ========================================================
    // E. Original timestamp preservation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreserveOriginalCompletionTimestamp(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        CommandResultResponse original =
                acceptFirstResult(fixture, request);

        Instant originalFinishedAt =
                original.finishedAt();

        clock.advance(Duration.ofSeconds(10));

        CommandResultResponse replay =
                report(fixture, request);

        assertReplay(original, replay);

        assertAll(
                () -> assertEquals(
                        originalFinishedAt,
                        replay.finishedAt()
                ),

                () -> assertNotEquals(
                        now(),
                        replay.finishedAt()
                ),

                () -> assertEquals(
                        originalFinishedAt,
                        loadCommand(fixture.commandId())
                                .getCompletedAt()
                ),

                () -> assertEquals(
                        originalFinishedAt,
                        loadAttempt(fixture.attemptId())
                                .getFinishedAt()
                )
        );
    }

    // ========================================================
    // F. Entity version preservation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldNotAdvanceEntityVersionsDuringReplay(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        acceptFirstResult(fixture, request);

        long commandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long attemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        clock.advance(Duration.ofSeconds(5));

        CommandResultResponse replay =
                report(fixture, request);

        assertTrue(replay.idempotentReplay());

        assertAll(
                () -> assertEquals(
                        commandVersion,
                        loadCommand(fixture.commandId())
                                .getVersion()
                ),

                () -> assertEquals(
                        attemptVersion,
                        loadAttempt(fixture.attemptId())
                                .getVersion()
                )
        );
    }

    // ========================================================
    // G. Persisted result preservation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreservePersistedResultAndErrorDetails(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        CommandResultResponse original =
                acceptFirstResult(fixture, request);

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.advance(Duration.ofSeconds(10));

        assertReplay(
                original,
                report(fixture, request)
        );

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // H. Replay after lease expiration — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptIdenticalReplayAfterLeaseExpiration(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        CommandResultResponse original =
                acceptFirstResult(fixture, request);

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(
                fixture.leaseExpiresAt()
                        .plusSeconds(1)
        );

        assertTrue(
                now().isAfter(fixture.leaseExpiresAt())
        );

        assertTrue(
                now().isBefore(fixture.commandExpiresAt())
        );

        CommandResultResponse replay =
                report(fixture, request);

        assertReplay(original, replay);

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // I. Replay after command expiration — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptIdenticalReplayAfterCommandExpiration(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        CommandResultResponse original =
                acceptFirstResult(fixture, request);

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        assertTrue(
                now().isAfter(fixture.commandExpiresAt())
        );

        assertTrue(
                now().isAfter(fixture.leaseExpiresAt())
        );

        assertReplay(
                original,
                report(fixture, request)
        );

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // J. Repeated replay consistency — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnConsistentAcknowledgementsAcrossReplays(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse original =
                acceptFirstResult(
                        fixture,
                        outcomeRequest(fixture, successful)
                );

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        for (int index = 0; index < 10; index++) {

            clock.advance(Duration.ofSeconds(5));

            CommandResultResponse replay =
                    report(
                            fixture,
                            outcomeRequest(fixture, successful)
                    );

            assertReplay(original, replay);
        }

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // K. Conflicting terminal status — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectConflictingTerminalOutcome(
            boolean originalSuccessful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        acceptFirstResult(
                fixture,
                outcomeRequest(fixture, originalSuccessful)
        );

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.advance(Duration.ofSeconds(1));

        assertConflict(
                fixture,
                outcomeRequest(fixture, !originalSuccessful)
        );

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // L. Conflicting error code — 1 test
    // ========================================================

    @Test
    void shouldRejectDifferentErrorCode() {

        ClaimedFixture fixture =
                createClaimedCommand();

        acceptFirstResult(
                fixture,
                failedRequest(fixture)
        );

        assertConflict(
                fixture,
                failedRequest(
                        fixture,
                        "DIFFERENT_ERROR",
                        ERROR_MESSAGE
                )
        );
    }

    // ========================================================
    // M. Conflicting error message — 1 test
    // ========================================================

    @Test
    void shouldRejectDifferentErrorMessage() {

        ClaimedFixture fixture =
                createClaimedCommand();

        acceptFirstResult(
                fixture,
                failedRequest(fixture)
        );

        assertConflict(
                fixture,
                failedRequest(
                        fixture,
                        ERROR_CODE,
                        "Different execution error"
                )
        );
    }

    // ========================================================
    // N. Conflicting optional error message — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectNullAndNonNullErrorMessageMismatch(
            boolean originalHasMessage
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        String originalMessage =
                originalHasMessage ? ERROR_MESSAGE : null;

        String repeatedMessage =
                originalHasMessage ? null : ERROR_MESSAGE;

        acceptFirstResult(
                fixture,
                failedRequest(
                        fixture,
                        ERROR_CODE,
                        originalMessage
                )
        );

        assertConflict(
                fixture,
                failedRequest(
                        fixture,
                        ERROR_CODE,
                        repeatedMessage
                )
        );
    }

    // ========================================================
    // O. Identical failure with null message — 1 test
    // ========================================================

    @Test
    void shouldAcceptIdenticalFailureWithNullErrorMessage() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse original =
                acceptFirstResult(
                        fixture,
                        failedRequest(
                                fixture,
                                ERROR_CODE,
                                null
                        )
                );

        clock.advance(Duration.ofSeconds(5));

        CommandResultResponse replay =
                report(
                        fixture,
                        failedRequest(
                                fixture,
                                ERROR_CODE,
                                null
                        )
                );

        assertReplay(original, replay);

        assertNull(
                loadAttempt(fixture.attemptId())
                        .getErrorMessage()
        );
    }

    // ========================================================
    // P. Rejected replay state preservation — 1 test
    // ========================================================

    @Test
    void shouldPreserveCommittedResultAfterRejectedReplay() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                failedRequest(fixture);

        CommandResultResponse original =
                acceptFirstResult(fixture, request);

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        assertConflict(
                fixture,
                successRequest(fixture)
        );

        assertConflict(
                fixture,
                failedRequest(
                        fixture,
                        "DIFFERENT_ERROR",
                        ERROR_MESSAGE
                )
        );

        assertConflict(
                fixture,
                failedRequest(
                        fixture,
                        ERROR_CODE,
                        "Conflicting message"
                )
        );

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );

        CommandResultResponse validReplay =
                report(fixture, request);

        assertReplay(original, validReplay);

        assertPersistedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }
}