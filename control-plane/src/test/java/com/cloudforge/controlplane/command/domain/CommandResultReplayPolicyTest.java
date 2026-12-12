package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandResultReplayPolicyTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final UUID OTHER_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final long REGISTRATION_EPOCH = 2L;

    private static final int ATTEMPT_NUMBER = 2;

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T10:00:00Z");

    private static final Instant FINISHED_AT =
            CLAIMED_AT.plusSeconds(10);

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private Command command;

    private CommandAttempt attempt;

    private CommandResultReplayPolicy policy;

    // ========================================================
    // B. Setup
    // ========================================================

    @BeforeEach
    void setUp() {

        command = mock(Command.class);

        attempt = mock(CommandAttempt.class);

        policy = new CommandResultReplayPolicy();

        configureIdentity();

        configureSuccessfulResult();

        configureCompletionTimes();
    }

    private void configureIdentity() {

        when(command.getId())
                .thenReturn(COMMAND_ID);

        when(command.getNodeId())
                .thenReturn(NODE_ID);

        when(command.getAttemptCount())
                .thenReturn(ATTEMPT_NUMBER);

        when(attempt.getId())
                .thenReturn(ATTEMPT_ID);

        when(attempt.getCommandId())
                .thenReturn(COMMAND_ID);

        when(attempt.getAttemptNumber())
                .thenReturn(ATTEMPT_NUMBER);

        when(attempt.getRegistrationEpoch())
                .thenReturn(REGISTRATION_EPOCH);

        when(attempt.matchesRegistrationEpoch(anyLong()))
                .thenAnswer(invocation ->
                        invocation.getArgument(0, Long.class)
                                == REGISTRATION_EPOCH
                );
    }

    private void configureSuccessfulResult() {

        when(command.getStatus())
                .thenReturn(CommandStatus.SUCCEEDED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.SUCCEEDED);

        when(attempt.getResult())
                .thenReturn(successResult());

        when(attempt.getErrorCode())
                .thenReturn(null);

        when(attempt.getErrorMessage())
                .thenReturn(null);
    }

    private void configureFailedResult(
            String errorCode,
            String errorMessage
    ) {

        when(command.getStatus())
                .thenReturn(CommandStatus.FAILED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.FAILED);

        when(attempt.getResult())
                .thenReturn(null);

        when(attempt.getErrorCode())
                .thenReturn(errorCode);

        when(attempt.getErrorMessage())
                .thenReturn(errorMessage);
    }

    private void configureCompletionTimes() {

        when(command.getCompletedAt())
                .thenReturn(FINISHED_AT);

        when(attempt.getFinishedAt())
                .thenReturn(FINISHED_AT);

        when(attempt.getClaimedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getLeaseExpiresAt())
                .thenReturn(LEASE_EXPIRES_AT);

        when(command.getExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT);
    }

    private void setCompletionTime(Instant completionTime) {

        when(command.getCompletedAt())
                .thenReturn(completionTime);

        when(attempt.getFinishedAt())
                .thenReturn(completionTime);
    }

    // ========================================================
    // C. Request fixtures
    // ========================================================

    private static JsonNode successResult() {

        return JsonNodeFactory.instance
                .objectNode()
                .put("acknowledged", true);
    }

    private static CommandResultRequest successRequest() {

        return new CommandResultRequest(
                ATTEMPT_ID,
                REGISTRATION_EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                successResult(),
                null,
                null
        );
    }

    private static CommandResultRequest failedRequest() {

        return failedRequest(
                ERROR_CODE,
                ERROR_MESSAGE
        );
    }

    private static CommandResultRequest failedRequest(
            String errorCode,
            String errorMessage
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                REGISTRATION_EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                null,
                errorCode,
                errorMessage
        );
    }

    private static CommandResultRequest successRequest(
            UUID attemptId,
            long registrationEpoch
    ) {

        return new CommandResultRequest(
                attemptId,
                registrationEpoch,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                successResult(),
                null,
                null
        );
    }

    // ========================================================
    // D. Assertion helpers
    // ========================================================

    private void assertRejected(
            CommandResultRequest request,
            CommandResultRejectionReason expectedReason
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> policy.evaluateReplay(
                                command,
                                attempt,
                                request
                        )
                );

        assertAll(
                () -> assertSame(
                        expectedReason,
                        exception.reason()
                ),

                () -> assertEquals(
                        "Command result submission rejected: "
                                + expectedReason.name(),
                        exception.getMessage()
                ),

                () -> assertNull(
                        exception.getCause()
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(LEASE_TOKEN)
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(ERROR_MESSAGE)
                )
        );
    }

    private CommandResultResponse evaluate(
            CommandResultRequest request
    ) {

        return policy.evaluateReplay(
                command,
                attempt,
                request
        ).orElseThrow();
    }

    private static void assertReplayResponse(
            CommandResultResponse response,
            CommandStatus expectedCommandStatus,
            CommandAttemptStatus expectedAttemptStatus,
            Instant expectedFinishedAt
    ) {

        assertAll(
                () -> assertEquals(
                        COMMAND_ID,
                        response.commandId()
                ),

                () -> assertEquals(
                        ATTEMPT_ID,
                        response.attemptId()
                ),

                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),

                () -> assertEquals(
                        REGISTRATION_EPOCH,
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        ATTEMPT_NUMBER,
                        response.attemptNumber()
                ),

                () -> assertSame(
                        expectedCommandStatus,
                        response.commandStatus()
                ),

                () -> assertSame(
                        expectedAttemptStatus,
                        response.attemptStatus()
                ),

                () -> assertEquals(
                        expectedFinishedAt,
                        response.finishedAt()
                ),

                () -> assertTrue(
                        response.idempotentReplay()
                ),

                () -> assertFalse(
                        response.isNewlyAccepted()
                )
        );
    }

    // ========================================================
    // E. Null input validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullCommand() {

        assertThrows(
                NullPointerException.class,
                () -> policy.evaluateReplay(
                        null,
                        attempt,
                        successRequest()
                )
        );
    }

    @Test
    void shouldRejectNullAttempt() {

        assertThrows(
                NullPointerException.class,
                () -> policy.evaluateReplay(
                        command,
                        null,
                        successRequest()
                )
        );
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                NullPointerException.class,
                () -> policy.evaluateReplay(
                        command,
                        attempt,
                        null
                )
        );
    }

    // ========================================================
    // F. Execution identity validation — 5 tests
    // ========================================================

    @Test
    void shouldRejectAttemptBelongingToAnotherCommand() {

        when(attempt.getCommandId())
                .thenReturn(OTHER_ID);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );
    }

    @Test
    void shouldRejectMismatchedAttemptIdentifier() {

        assertRejected(
                successRequest(
                        OTHER_ID,
                        REGISTRATION_EPOCH
                ),

                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            3
    })
    void shouldRejectNonCurrentAttempt(
            int attemptNumber
    ) {

        when(attempt.getAttemptNumber())
                .thenReturn(attemptNumber);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .STALE_ATTEMPT
        );
    }

    @Test
    void shouldRejectMismatchedAttemptRegistrationEpoch() {

        assertRejected(
                successRequest(
                        ATTEMPT_ID,
                        REGISTRATION_EPOCH + 1
                ),

                CommandResultRejectionReason
                        .ATTEMPT_EPOCH_MISMATCH
        );
    }

    // ========================================================
    // G. Non-result lifecycle states — 5 tests
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "CLAIMED, CLAIMED",
            "PENDING, LEASE_EXPIRED",
            "RECONCILING, LEASE_EXPIRED",
            "CANCELLED, CANCELLED",
            "EXPIRED, LEASE_EXPIRED"
    })
    void shouldReturnEmptyWhenNoPersistedExecutionResultExists(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) {

        when(command.getStatus())
                .thenReturn(commandStatus);

        when(attempt.getStatus())
                .thenReturn(attemptStatus);

        Optional<CommandResultResponse> response =
                policy.evaluateReplay(
                        command,
                        attempt,
                        successRequest()
                );

        assertTrue(response.isEmpty());

        verify(attempt, never())
                .getResult();

        verify(attempt, never())
                .getFinishedAt();

        verify(command, never())
                .getCompletedAt();
    }

    // ========================================================
    // H. Successful replay — 2 tests
    // ========================================================

    @Test
    void shouldReturnOriginalSuccessfulAcknowledgement() {

        CommandResultResponse response =
                evaluate(successRequest());

        assertReplayResponse(
                response,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                FINISHED_AT
        );

        assertTrue(response.isSucceeded());

        assertFalse(response.isFailed());
    }

    @Test
    void shouldUseStructuralResultEquality() {

        JsonNode storedResult = successResult();

        CommandResultRequest request =
                successRequest();

        assertNotSame(
                storedResult,
                request.result()
        );

        when(attempt.getResult())
                .thenReturn(storedResult);

        assertReplayResponse(
                evaluate(request),
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                FINISHED_AT
        );
    }

    // ========================================================
    // I. Failed replay — 2 tests
    // ========================================================

    @Test
    void shouldReturnOriginalFailedAcknowledgement() {

        configureFailedResult(
                ERROR_CODE,
                ERROR_MESSAGE
        );

        CommandResultResponse response =
                evaluate(failedRequest());

        assertReplayResponse(
                response,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                FINISHED_AT
        );

        assertTrue(response.isFailed());

        assertFalse(response.isSucceeded());
    }

    @Test
    void shouldAcceptIdenticalFailureWithNullErrorMessage() {

        configureFailedResult(
                ERROR_CODE,
                null
        );

        assertReplayResponse(
                evaluate(
                        failedRequest(
                                ERROR_CODE,
                                null
                        )
                ),

                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                FINISHED_AT
        );
    }

    // ========================================================
    // J. Conflicting terminal statuses — 6 tests
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "SUCCEEDED, SUCCEEDED, FAILED",
            "FAILED, FAILED, SUCCEEDED",
            "SUCCEEDED, FAILED, SUCCEEDED",
            "FAILED, SUCCEEDED, FAILED",
            "CLAIMED, SUCCEEDED, SUCCEEDED",
            "FAILED, CLAIMED, FAILED"
    })
    void shouldRejectConflictingTerminalStatuses(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus,
            CommandAttemptStatus submittedStatus
    ) {

        when(command.getStatus())
                .thenReturn(commandStatus);

        when(attempt.getStatus())
                .thenReturn(attemptStatus);

        CommandResultRequest request =
                submittedStatus == CommandAttemptStatus.SUCCEEDED

                        ? successRequest()

                        : failedRequest();

        assertRejected(
                request,

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );

        verify(attempt, never())
                .getFinishedAt();
    }

    // ========================================================
    // K. Result and error equality — 7 tests
    // ========================================================

    @Test
    void shouldRejectDifferentPersistedResult() {

        when(attempt.getResult())
                .thenReturn(
                        JsonNodeFactory.instance
                                .objectNode()
                                .put("acknowledged", false)
                );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectMissingPersistedSuccessResult() {

        when(attempt.getResult())
                .thenReturn(null);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectUnexpectedPersistedFailureResult() {

        configureFailedResult(
                ERROR_CODE,
                ERROR_MESSAGE
        );

        when(attempt.getResult())
                .thenReturn(successResult());

        assertRejected(
                failedRequest(),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectDifferentErrorCode() {

        configureFailedResult(
                ERROR_CODE,
                ERROR_MESSAGE
        );

        assertRejected(
                failedRequest(
                        "DIFFERENT_ERROR",
                        ERROR_MESSAGE
                ),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectDifferentErrorMessage() {

        configureFailedResult(
                ERROR_CODE,
                ERROR_MESSAGE
        );

        assertRejected(
                failedRequest(
                        ERROR_CODE,
                        "Different execution error"
                ),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectMissingSubmittedErrorMessage() {

        configureFailedResult(
                ERROR_CODE,
                ERROR_MESSAGE
        );

        assertRejected(
                failedRequest(
                        ERROR_CODE,
                        null
                ),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    @Test
    void shouldRejectUnexpectedSubmittedErrorMessage() {

        configureFailedResult(
                ERROR_CODE,
                null
        );

        assertRejected(
                failedRequest(),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );
    }

    // ========================================================
    // L. Invalid persisted completion timestamps — 10 tests
    // ========================================================

    @Test
    void shouldRejectMissingAttemptCompletionTime() {

        when(attempt.getFinishedAt())
                .thenReturn(null);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @Test
    void shouldRejectMissingCommandCompletionTime() {

        when(command.getCompletedAt())
                .thenReturn(null);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @Test
    void shouldRejectDifferentCommandAndAttemptCompletionTimes() {

        when(command.getCompletedAt())
                .thenReturn(
                        FINISHED_AT.plus(
                                1,
                                ChronoUnit.MICROS
                        )
                );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            999L
    })
    void shouldRejectNonMicrosecondCompletionPrecision(
            long nanoseconds
    ) {

        setCompletionTime(
                FINISHED_AT.plusNanos(nanoseconds)
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @Test
    void shouldRejectCompletionBeforeOriginalClaim() {

        setCompletionTime(
                CLAIMED_AT.minus(
                        1,
                        ChronoUnit.MICROS
                )
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            1L
    })
    void shouldRejectOriginalCompletionAtOrAfterLeaseExpiry(
            long microseconds
    ) {

        setCompletionTime(
                LEASE_EXPIRES_AT.plus(
                        microseconds,
                        ChronoUnit.MICROS
                )
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            1L
    })
    void shouldRejectOriginalCompletionAtOrAfterCommandExpiry(
            long microseconds
    ) {

        when(attempt.getLeaseExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT);

        setCompletionTime(
                COMMAND_EXPIRES_AT.plus(
                        microseconds,
                        ChronoUnit.MICROS
                )
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    // ========================================================
    // M. Valid completion timestamp boundaries — 3 tests
    // ========================================================

    @Test
    void shouldAcceptOriginalCompletionAtClaimTimestamp() {

        setCompletionTime(CLAIMED_AT);

        assertReplayResponse(
                evaluate(successRequest()),
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                CLAIMED_AT
        );
    }

    @Test
    void shouldAcceptOriginalCompletionImmediatelyBeforeLeaseExpiry() {

        Instant completionTime =
                LEASE_EXPIRES_AT.minus(
                        1,
                        ChronoUnit.MICROS
                );

        setCompletionTime(completionTime);

        assertReplayResponse(
                evaluate(successRequest()),
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                completionTime
        );
    }

    @Test
    void shouldAcceptOriginalCompletionImmediatelyBeforeCommandExpiry() {

        when(attempt.getLeaseExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT);

        Instant completionTime =
                COMMAND_EXPIRES_AT.minus(
                        1,
                        ChronoUnit.MICROS
                );

        setCompletionTime(completionTime);

        assertReplayResponse(
                evaluate(successRequest()),
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                completionTime
        );
    }

    // ========================================================
    // N. Entity mutation protection — 2 tests
    // ========================================================

    @Test
    void shouldNotModifyEntitiesDuringSuccessfulReplay() {

        evaluate(successRequest());

        assertNoLifecycleMutations();
    }

    @Test
    void shouldNotModifyEntitiesDuringRejectedReplay() {

        assertRejected(
                failedRequest(),

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );

        assertNoLifecycleMutations();
    }

    private void assertNoLifecycleMutations() {

        verify(command, never())
                .markSucceeded(any(Instant.class));

        verify(command, never())
                .markFailed(any(Instant.class));

        verify(command, never())
                .markClaimed(any(Instant.class));

        verify(command, never())
                .scheduleRetry(
                        any(Instant.class),
                        any(Instant.class)
                );

        verify(command, never())
                .markReconciling(any(Instant.class));

        verify(command, never())
                .cancel(any(Instant.class));

        verify(command, never())
                .markExpired(any(Instant.class));

        verify(attempt, never())
                .markSucceeded(
                        nullable(JsonNode.class),
                        any(Instant.class)
                );

        verify(attempt, never())
                .markFailed(
                        nullable(String.class),
                        nullable(String.class),
                        nullable(JsonNode.class),
                        any(Instant.class)
                );

        verify(attempt, never())
                .markLeaseExpired(any(Instant.class));

        verify(attempt, never())
                .cancel(any(Instant.class));
    }

    // ========================================================
    // O. Repeated replay consistency — 1 test
    // ========================================================

    @Test
    void shouldReturnConsistentAcknowledgementAcrossRepeatedReplays() {

        CommandResultRequest request =
                successRequest();

        CommandResultResponse first =
                evaluate(request);

        for (int index = 0; index < 10; index++) {

            CommandResultResponse replay =
                    evaluate(request);

            assertAll(
                    () -> assertEquals(
                            first,
                            replay
                    ),

                    () -> assertEquals(
                            FINISHED_AT,
                            replay.finishedAt()
                    ),

                    () -> assertTrue(
                            replay.idempotentReplay()
                    )
            );
        }

        assertNoLifecycleMutations();
    }
}