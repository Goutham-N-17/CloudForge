package com.cloudforge.agent.dto;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AgentCommandResultResponseTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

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

    private static final long EPOCH = 1L;

    private static final int ATTEMPT_NUMBER = 1;

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String OTHER_LEASE_TOKEN =
            "C".repeat(42) + "A";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final Instant FINISHED_AT =
            CLAIMED_AT.plusSeconds(5);

    private static ObjectNode validResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private static AgentCommandAssignment assignment() {

        return assignmentWithDeadlines(
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private static AgentCommandAssignment assignmentWithDeadlines(
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                MAPPER.createObjectNode(),
                ATTEMPT_NUMBER,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                leaseExpiresAt,
                commandExpiresAt
        );
    }

    private static AgentCommandResultRequest successRequest() {

        return AgentCommandResultRequest.from(
                assignment(),
                CommandExecutionOutcome.succeeded(
                        validResult()
                )
        );
    }

    private static AgentCommandResultRequest failureRequest() {

        return AgentCommandResultRequest.from(
                assignment(),
                CommandExecutionOutcome.failed(
                        "EXECUTION_FAILED",
                        "Command execution failed"
                )
        );
    }

    private static AgentCommandResultResponse response(
            UUID commandId,
            UUID attemptId,
            UUID nodeId,
            long epoch,
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus,
            int attemptNumber,
            Instant finishedAt,
            boolean replay
    ) {

        return new AgentCommandResultResponse(
                commandId,
                attemptId,
                nodeId,
                epoch,
                commandStatus,
                attemptStatus,
                attemptNumber,
                finishedAt,
                replay
        );
    }

    private static AgentCommandResultResponse success(
            boolean replay
    ) {

        return response(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                ATTEMPT_NUMBER,
                FINISHED_AT,
                replay
        );
    }

    private static AgentCommandResultResponse failure(
            boolean replay
    ) {

        return response(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                ATTEMPT_NUMBER,
                FINISHED_AT,
                replay
        );
    }

    private static AgentCommandResultResponse successAt(
            Instant finishedAt
    ) {

        return response(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                ATTEMPT_NUMBER,
                finishedAt,
                false
        );
    }

    private static AgentCommandResultResponse successWithIdentity(
            UUID commandId,
            UUID attemptId,
            UUID nodeId,
            long epoch,
            int attemptNumber
    ) {

        return response(
                commandId,
                attemptId,
                nodeId,
                epoch,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                attemptNumber,
                FINISHED_AT,
                false
        );
    }

    private static AgentCommandResultRequest requestWithIdentity(
            UUID attemptId,
            long epoch,
            String token
    ) {

        return new AgentCommandResultRequest(
                attemptId,
                epoch,
                token,
                CommandAttemptStatus.SUCCEEDED,
                validResult(),
                null,
                null
        );
    }

    // ========================================================
    // B. Valid response construction — 4 tests
    // ========================================================

    @Test
    void shouldConstructSuccessfulResponse() {

        AgentCommandResultResponse response =
                success(false);

        assertAll(
                () -> assertEquals(
                        COMMAND_ID, response.commandId()
                ),
                () -> assertEquals(
                        ATTEMPT_ID, response.attemptId()
                ),
                () -> assertEquals(
                        NODE_ID, response.nodeId()
                ),
                () -> assertEquals(
                        EPOCH, response.registrationEpoch()
                ),
                () -> assertEquals(
                        CommandStatus.SUCCEEDED,
                        response.commandStatus()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        response.attemptStatus()
                ),
                () -> assertEquals(
                        ATTEMPT_NUMBER,
                        response.attemptNumber()
                ),
                () -> assertEquals(
                        FINISHED_AT, response.finishedAt()
                ),
                () -> assertFalse(
                        response.idempotentReplay()
                )
        );
    }

    @Test
    void shouldConstructFailedResponse() {

        AgentCommandResultResponse response =
                failure(false);

        assertAll(
                () -> assertEquals(
                        CommandStatus.FAILED,
                        response.commandStatus()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        response.attemptStatus()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    @Test
    void shouldConstructSuccessfulReplay() {

        assertTrue(
                success(true).idempotentReplay()
        );
    }

    @Test
    void shouldConstructFailedReplay() {

        assertTrue(
                failure(true).idempotentReplay()
        );
    }

    // ========================================================
    // C. Required identifiers — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,
                () -> successWithIdentity(
                        null,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                )
        );
    }

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> successWithIdentity(
                        COMMAND_ID,
                        null,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                )
        );
    }

    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> successWithIdentity(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        null,
                        EPOCH,
                        ATTEMPT_NUMBER
                )
        );
    }

    // ========================================================
    // D. Registration epoch — 7 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            Long.MIN_VALUE,
            -100L,
            -2L,
            -1L,
            0L
    })
    void shouldRejectNonPositiveEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> successWithIdentity(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        epoch,
                        ATTEMPT_NUMBER
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, Long.MAX_VALUE})
    void shouldAcceptPositiveEpoch(long epoch) {

        assertEquals(
                epoch,
                successWithIdentity(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        epoch,
                        ATTEMPT_NUMBER
                ).registrationEpoch()
        );
    }

    // ========================================================
    // E. Attempt number — 12 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -100,
            -1,
            0,
            11,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidAttemptNumber(int number) {

        assertThrows(
                IllegalArgumentException.class,
                () -> successWithIdentity(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        number
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 5, 9, 10})
    void shouldAcceptValidAttemptNumber(int number) {

        assertEquals(
                number,
                successWithIdentity(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        number
                ).attemptNumber()
        );
    }

    // ========================================================
    // F. Lifecycle combinations — 35 tests
    // ========================================================

    static Stream<Arguments> statusCombinations() {

        return Arrays.stream(CommandStatus.values())
                .flatMap(commandStatus ->
                        Arrays.stream(
                                CommandAttemptStatus.values()
                        ).map(attemptStatus ->
                                Arguments.of(
                                        commandStatus,
                                        attemptStatus
                                )
                        )
                );
    }

    @ParameterizedTest(name = "{0} / {1}")
    @MethodSource("statusCombinations")
    void shouldEnforceLifecycleStatusCombination(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) {

        boolean valid =
                (commandStatus == CommandStatus.SUCCEEDED
                        && attemptStatus
                        == CommandAttemptStatus.SUCCEEDED)
                || (commandStatus == CommandStatus.FAILED
                        && attemptStatus
                        == CommandAttemptStatus.FAILED);

        if (valid) {

            AgentCommandResultResponse response =
                    assertDoesNotThrow(
                            () -> response(
                                    COMMAND_ID,
                                    ATTEMPT_ID,
                                    NODE_ID,
                                    EPOCH,
                                    commandStatus,
                                    attemptStatus,
                                    ATTEMPT_NUMBER,
                                    FINISHED_AT,
                                    false
                            )
                    );

            assertAll(
                    () -> assertEquals(
                            commandStatus,
                            response.commandStatus()
                    ),
                    () -> assertEquals(
                            attemptStatus,
                            response.attemptStatus()
                    )
            );

        } else {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> response(
                            COMMAND_ID,
                            ATTEMPT_ID,
                            NODE_ID,
                            EPOCH,
                            commandStatus,
                            attemptStatus,
                            ATTEMPT_NUMBER,
                            FINISHED_AT,
                            false
                    )
            );
        }
    }

    // ========================================================
    // G. Null status validation — 2 tests
    // ========================================================

    @Test
    void shouldRejectNullCommandStatus() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        null,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    @Test
    void shouldRejectNullAttemptStatus() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        null,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    // ========================================================
    // H. Timestamp precision — 13 tests
    // ========================================================

    @Test
    void shouldRejectNullCompletionTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> successAt(null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-12T05:00:05Z",
            "2026-12-12T05:00:05.001Z",
            "2026-12-12T05:00:05.123Z",
            "2026-12-12T05:00:05.000001Z",
            "2026-12-12T05:00:05.123456Z",
            "2026-12-12T05:00:05.123456000Z"
    })
    void shouldAcceptMicrosecondPrecision(
            String timestamp
    ) {

        Instant finishedAt = Instant.parse(timestamp);

        assertEquals(
                finishedAt,
                successAt(finishedAt).finishedAt()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-12T05:00:05.000000001Z",
            "2026-12-12T05:00:05.000000999Z",
            "2026-12-12T05:00:05.123456001Z",
            "2026-12-12T05:00:05.123456789Z",
            "2026-12-12T05:00:05.999999999Z",
            "2026-12-12T05:00:05.000001001Z"
    })
    void shouldRejectSubMicrosecondPrecision(
            String timestamp
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> successAt(
                        Instant.parse(timestamp)
                )
        );
    }

    // ========================================================
    // I. Assignment identity matching — 7 tests
    // ========================================================

    @Test
    void shouldMatchOriginalAssignment() {

        assertTrue(
                success(false).matchesAssignment(
                        assignment()
                )
        );
    }

    @Test
    void shouldRejectNullAssignment() {

        assertFalse(
                success(false).matchesAssignment(null)
        );
    }

    static Stream<Arguments> mismatchedAssignmentIdentities() {

        return Stream.of(
                Arguments.of(
                        OTHER_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                ),
                Arguments.of(
                        COMMAND_ID,
                        OTHER_ID,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                ),
                Arguments.of(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        OTHER_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                ),
                Arguments.of(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH + 1,
                        ATTEMPT_NUMBER
                ),
                Arguments.of(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER + 1
                )
        );
    }

    @ParameterizedTest
    @MethodSource("mismatchedAssignmentIdentities")
    void shouldRejectMismatchedAssignmentIdentity(
            UUID commandId,
            UUID attemptId,
            UUID nodeId,
            long epoch,
            int attemptNumber
    ) {

        AgentCommandResultResponse response =
                successWithIdentity(
                        commandId,
                        attemptId,
                        nodeId,
                        epoch,
                        attemptNumber
                );

        assertFalse(
                response.matchesAssignment(
                        assignment()
                )
        );
    }

    // ========================================================
    // J. Completion window validation — 10 tests
    // ========================================================

    static Stream<Arguments> completionBoundaries() {

        return Stream.of(
                Arguments.of(
                        CLAIMED_AT.minusNanos(1000),
                        false
                ),
                Arguments.of(CLAIMED_AT, true),
                Arguments.of(
                        CLAIMED_AT.plusNanos(1000),
                        true
                ),
                Arguments.of(FINISHED_AT, true),
                Arguments.of(
                        LEASE_EXPIRES_AT.minusNanos(1000),
                        true
                ),
                Arguments.of(LEASE_EXPIRES_AT, false),
                Arguments.of(
                        LEASE_EXPIRES_AT.plusNanos(1000),
                        false
                ),
                Arguments.of(COMMAND_EXPIRES_AT, false)
        );
    }

    @ParameterizedTest
    @MethodSource("completionBoundaries")
    void shouldEnforceCompletionWindow(
            Instant finishedAt,
            boolean expected
    ) {

        assertEquals(
                expected,
                successAt(finishedAt)
                        .hasValidCompletionTimeFor(
                                assignment()
                        )
        );
    }

    @Test
    void shouldRejectNullAssignmentForCompletionCheck() {

        assertFalse(
                success(false)
                        .hasValidCompletionTimeFor(null)
        );
    }

    @Test
    void shouldRejectExactAbsoluteCommandDeadline() {

        Instant deadline =
                CLAIMED_AT.plusSeconds(10);

        AgentCommandAssignment assignment =
                assignmentWithDeadlines(
                        deadline,
                        deadline
                );

        assertAll(
                () -> assertTrue(
                        successAt(
                                deadline.minusNanos(1000)
                        ).hasValidCompletionTimeFor(
                                assignment
                        )
                ),
                () -> assertFalse(
                        successAt(deadline)
                                .hasValidCompletionTimeFor(
                                        assignment
                                )
                )
        );
    }

    // ========================================================
    // K. Submission matching — 6 tests
    // ========================================================

    @Test
    void shouldMatchSuccessfulSubmission() {

        assertTrue(
                success(false).matchesSubmission(
                        successRequest()
                )
        );
    }

    @Test
    void shouldMatchFailedSubmission() {

        assertTrue(
                failure(false).matchesSubmission(
                        failureRequest()
                )
        );
    }

    @Test
    void shouldRejectNullSubmission() {

        assertFalse(
                success(false).matchesSubmission(null)
        );
    }

    @Test
    void shouldRejectDifferentSubmittedAttempt() {

        assertFalse(
                success(false).matchesSubmission(
                        requestWithIdentity(
                                OTHER_ID,
                                EPOCH,
                                LEASE_TOKEN
                        )
                )
        );
    }

    @Test
    void shouldRejectDifferentSubmittedEpoch() {

        assertFalse(
                success(false).matchesSubmission(
                        requestWithIdentity(
                                ATTEMPT_ID,
                                EPOCH + 1,
                                LEASE_TOKEN
                        )
                )
        );
    }

    @Test
    void shouldRejectDifferentSubmittedStatus() {

        assertAll(
                () -> assertFalse(
                        success(false).matchesSubmission(
                                failureRequest()
                        )
                ),
                () -> assertFalse(
                        failure(false).matchesSubmission(
                                successRequest()
                        )
                )
        );
    }

    // ========================================================
    // L. Combined acknowledgement validation — 12 tests
    // ========================================================

    @Test
    void shouldAcknowledgeSuccessfulResult() {

        assertTrue(
                success(false).acknowledges(
                        assignment(),
                        successRequest()
                )
        );
    }

    @Test
    void shouldAcknowledgeFailedResult() {

        assertTrue(
                failure(false).acknowledges(
                        assignment(),
                        failureRequest()
                )
        );
    }

    @Test
    void shouldAcknowledgeSuccessfulReplay() {

        assertTrue(
                success(true).acknowledges(
                        assignment(),
                        successRequest()
                )
        );
    }

    @Test
    void shouldAcknowledgeFailedReplay() {

        assertTrue(
                failure(true).acknowledges(
                        assignment(),
                        failureRequest()
                )
        );
    }

    @Test
    void shouldRejectNullAssignmentInCombinedCheck() {

        assertFalse(
                success(false).acknowledges(
                        null,
                        successRequest()
                )
        );
    }

    @Test
    void shouldRejectNullRequestInCombinedCheck() {

        assertFalse(
                success(false).acknowledges(
                        assignment(),
                        null
                )
        );
    }

    @Test
    void shouldRejectBothNullArguments() {

        assertFalse(
                success(false).acknowledges(
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectWrongCommandAcknowledgement() {

        AgentCommandResultResponse response =
                successWithIdentity(
                        OTHER_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        ATTEMPT_NUMBER
                );

        assertFalse(
                response.acknowledges(
                        assignment(),
                        successRequest()
                )
        );
    }

    @Test
    void shouldRejectWrongSubmittedAttempt() {

        assertFalse(
                success(false).acknowledges(
                        assignment(),
                        requestWithIdentity(
                                OTHER_ID,
                                EPOCH,
                                LEASE_TOKEN
                        )
                )
        );
    }

    @Test
    void shouldRejectWrongSubmittedLeaseToken() {

        AgentCommandResultRequest request =
                requestWithIdentity(
                        ATTEMPT_ID,
                        EPOCH,
                        OTHER_LEASE_TOKEN
                );

        AgentCommandResultResponse response =
                success(false);

        assertAll(
                () -> assertTrue(
                        response.matchesAssignment(
                                assignment()
                        )
                ),
                () -> assertTrue(
                        response.matchesSubmission(
                                request
                        )
                ),
                () -> assertFalse(
                        response.acknowledges(
                                assignment(),
                                request
                        )
                )
        );
    }

    @Test
    void shouldRejectWrongSubmittedExecutionStatus() {

        assertFalse(
                success(false).acknowledges(
                        assignment(),
                        failureRequest()
                )
        );
    }

    @Test
    void shouldRejectCompletionOutsideLeaseEvenForReplay() {

        AgentCommandResultResponse response =
                response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        LEASE_EXPIRES_AT,
                        true
                );

        assertFalse(
                response.acknowledges(
                        assignment(),
                        successRequest()
                )
        );
    }

    // ========================================================
    // M. Replay and status helpers — 4 tests
    // ========================================================

    @Test
    void shouldExposeNewlyAcceptedSuccess() {

        AgentCommandResultResponse response =
                success(false);

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertFalse(response.isFailed()),
                () -> assertTrue(
                        response.isNewlyAccepted()
                ),
                () -> assertFalse(
                        response.idempotentReplay()
                )
        );
    }

    @Test
    void shouldExposeNewlyAcceptedFailure() {

        AgentCommandResultResponse response =
                failure(false);

        assertAll(
                () -> assertFalse(response.isSucceeded()),
                () -> assertTrue(response.isFailed()),
                () -> assertTrue(
                        response.isNewlyAccepted()
                )
        );
    }

    @Test
    void shouldExposeSuccessfulReplayMetadata() {

        AgentCommandResultResponse response =
                success(true);

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertTrue(
                        response.idempotentReplay()
                ),
                () -> assertFalse(
                        response.isNewlyAccepted()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    @Test
    void shouldExposeFailedReplayMetadata() {

        AgentCommandResultResponse response =
                failure(true);

        assertAll(
                () -> assertTrue(response.isFailed()),
                () -> assertTrue(
                        response.idempotentReplay()
                ),
                () -> assertFalse(
                        response.isNewlyAccepted()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    // ========================================================
    // N. Record equality — 3 tests
    // ========================================================

    @Test
    void shouldPreserveRecordEqualityAndHashCode() {

        AgentCommandResultResponse first =
                success(false);

        AgentCommandResultResponse second =
                success(false);

        assertAll(
                () -> assertNotSame(first, second),
                () -> assertEquals(first, second),
                () -> assertEquals(
                        first.hashCode(),
                        second.hashCode()
                )
        );
    }

    @Test
    void shouldDistinguishReplayFromNewAcceptance() {

        assertNotEquals(
                success(false),
                success(true)
        );
    }

    @Test
    void shouldDistinguishSuccessFromFailure() {

        assertNotEquals(
                success(false),
                failure(false)
        );
    }
}