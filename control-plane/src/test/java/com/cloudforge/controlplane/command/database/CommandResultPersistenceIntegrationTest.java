package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultPersistenceIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Test constants
    // ========================================================

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    // ========================================================
    // B. Invocation helpers
    // ========================================================

    private CommandResultResponse reportSuccess(
            ClaimedFixture fixture
    ) {

        clock.advance(
                Duration.ofSeconds(5)
        );

        return report(
                fixture,
                successRequest(fixture)
        );
    }

    private CommandResultResponse reportFailure(
            ClaimedFixture fixture
    ) {

        clock.advance(
                Duration.ofSeconds(5)
        );

        return report(
                fixture,
                failedRequest(fixture)
        );
    }

    private CommandResultResponse reportOutcome(
            ClaimedFixture fixture,
            boolean successful
    ) {

        return successful

                ? reportSuccess(fixture)

                : reportFailure(fixture);
    }

    // ========================================================
    // C. Assertion helpers
    // ========================================================

    private void assertAcknowledgement(
            ClaimedFixture fixture,
            CommandResultResponse response,
            CommandStatus expectedCommandStatus,
            CommandAttemptStatus expectedAttemptStatus
    ) {

        assertAll(
                () -> assertEquals(
                        fixture.commandId(),
                        response.commandId()
                ),

                () -> assertEquals(
                        fixture.attemptId(),
                        response.attemptId()
                ),

                () -> assertEquals(
                        fixture.node().nodeId(),
                        response.nodeId()
                ),

                () -> assertEquals(
                        fixture.node().registrationEpoch(),
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        response.attemptNumber()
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
                        now(),
                        response.finishedAt()
                ),

                () -> assertFalse(
                        response.idempotentReplay()
                ),

                () -> assertTrue(
                        response.isNewlyAccepted()
                )
        );
    }

    private void assertStillClaimed(
            ClaimedFixture fixture
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.CLAIMED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()
                ),

                () -> assertNull(
                        command.getCompletedAt()
                ),

                () -> assertNull(
                        attempt.getFinishedAt()
                ),

                () -> assertNull(
                        attempt.getResult()
                ),

                () -> assertNull(
                        attempt.getErrorCode()
                ),

                () -> assertNull(
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    // ========================================================
    // D. Successful result acknowledgement — 1 test
    // ========================================================

    @Test
    void shouldReturnSuccessfulResultAcknowledgement() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportSuccess(fixture);

        assertAcknowledgement(
                fixture,
                response,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED
        );

        assertTrue(response.isSucceeded());

        assertFalse(response.isFailed());
    }

    // ========================================================
    // E. Successful command persistence — 1 test
    // ========================================================

    @Test
    void shouldPersistSuccessfulCommandState() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportSuccess(fixture);

        Command command =
                loadCommand(fixture.commandId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.SUCCEEDED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        fixture.commandExpiresAt(),
                        command.getExpiresAt()
                )
        );
    }

    // ========================================================
    // F. Successful attempt persistence — 1 test
    // ========================================================

    @Test
    void shouldPersistSuccessfulAttemptResult() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportSuccess(fixture);

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        successRequest(fixture).result(),
                        attempt.getResult()
                ),

                () -> assertNull(
                        attempt.getErrorCode()
                ),

                () -> assertNull(
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getUpdatedAt()
                )
        );
    }

    // ========================================================
    // G. Failed result acknowledgement — 1 test
    // ========================================================

    @Test
    void shouldReturnFailedResultAcknowledgement() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportFailure(fixture);

        assertAcknowledgement(
                fixture,
                response,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED
        );

        assertTrue(response.isFailed());

        assertFalse(response.isSucceeded());
    }

    // ========================================================
    // H. Failed command persistence — 1 test
    // ========================================================

    @Test
    void shouldPersistFailedCommandState() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportFailure(fixture);

        Command command =
                loadCommand(fixture.commandId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.FAILED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        fixture.commandExpiresAt(),
                        command.getExpiresAt()
                )
        );
    }

    // ========================================================
    // I. Failed attempt persistence — 1 test
    // ========================================================

    @Test
    void shouldPersistFailedAttemptErrorDetails() {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportFailure(fixture);

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        ERROR_CODE,
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        ERROR_MESSAGE,
                        attempt.getErrorMessage()
                ),

                () -> assertNull(
                        attempt.getResult()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getUpdatedAt()
                )
        );
    }

    // ========================================================
    // J. Optional error message — 1 test
    // ========================================================

    @Test
    void shouldPersistFailureWithoutOptionalErrorMessage() {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(
                Duration.ofSeconds(5)
        );

        CommandResultResponse response =
                report(
                        fixture,
                        failedRequest(
                                fixture,
                                ERROR_CODE,
                                null
                        )
                );

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertTrue(
                        response.isFailed()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        ERROR_CODE,
                        attempt.getErrorCode()
                ),

                () -> assertNull(
                        attempt.getErrorMessage()
                ),

                () -> assertNull(
                        attempt.getResult()
                )
        );
    }

    // ========================================================
    // K. Retry prevention — 1 test
    // ========================================================

    @Test
    void shouldNotScheduleRetryAfterFailedResult() {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command before =
                loadCommand(fixture.commandId());

        assertTrue(
                before.getAttemptCount()
                        < before.getMaxAttempts()
        );

        reportFailure(fixture);

        Command after =
                loadCommand(fixture.commandId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.FAILED,
                        after.getStatus()
                ),

                () -> assertEquals(
                        before.getAttemptCount(),
                        after.getAttemptCount()
                ),

                () -> assertEquals(
                        before.getAvailableAt(),
                        after.getAvailableAt()
                ),

                () -> assertNotNull(
                        after.getCompletedAt()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    // ========================================================
    // L. Completion timestamp consistency — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldPersistIdenticalCompletionTimestamps(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportOutcome(
                        fixture,
                        successful
                );

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        Instant completedAt =
                response.finishedAt();

        assertAll(
                () -> assertEquals(
                        now(),
                        completedAt
                ),

                () -> assertEquals(
                        completedAt,
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        completedAt,
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        completedAt,
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        completedAt,
                        attempt.getUpdatedAt()
                ),

                () -> assertFalse(
                        completedAt.isBefore(
                                fixture.claimedAt()
                        )
                ),

                () -> assertTrue(
                        completedAt.isBefore(
                                fixture.leaseExpiresAt()
                        )
                )
        );
    }

    // ========================================================
    // M. Timestamp normalization — 1 test
    // ========================================================

    @Test
    void shouldPersistMicrosecondNormalizedServerTime() {

        ClaimedFixture fixture =
                createClaimedCommand();

        Instant original =
                fixture.claimedAt()
                        .plusSeconds(5)
                        .plusNanos(789);

        clock.setTime(original);

        Instant expected =
                original.truncatedTo(
                        ChronoUnit.MICROS
                );

        CommandResultResponse response =
                report(
                        fixture,
                        successRequest(fixture)
                );

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        expected,
                        response.finishedAt()
                ),

                () -> assertEquals(
                        expected,
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        expected,
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        0,
                        response.finishedAt().getNano()
                                % 1000
                )
        );
    }

    // ========================================================
    // N. Execution identity preservation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldPreserveOriginalExecutionIdentity(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        reportOutcome(
                fixture,
                successful
        );

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        originalCommand.getId(),
                        command.getId()
                ),

                () -> assertEquals(
                        originalCommand.getNodeId(),
                        command.getNodeId()
                ),

                () -> assertEquals(
                        originalCommand.getIdempotencyKey(),
                        command.getIdempotencyKey()
                ),

                () -> assertEquals(
                        originalCommand.getPayload(),
                        command.getPayload()
                ),

                () -> assertEquals(
                        originalCommand.getCommandType(),
                        command.getCommandType()
                ),

                () -> assertEquals(
                        originalAttempt.getId(),
                        attempt.getId()
                ),

                () -> assertEquals(
                        originalAttempt.getCommandId(),
                        attempt.getCommandId()
                ),

                () -> assertEquals(
                        originalAttempt.getRegistrationEpoch(),
                        attempt.getRegistrationEpoch()
                ),

                () -> assertEquals(
                        originalAttempt.getAttemptNumber(),
                        attempt.getAttemptNumber()
                ),

                () -> assertEquals(
                        originalAttempt.getClaimedAt(),
                        attempt.getClaimedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getLeaseExpiresAt(),
                        attempt.getLeaseExpiresAt()
                ),

                () -> assertEquals(
                        originalAttempt.getLeaseTokenHash(),
                        attempt.getLeaseTokenHash()
                )
        );
    }

    // ========================================================
    // O. Attempt count preservation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldNotCreateAdditionalExecutionAttempts(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        long initialAttemptCount =
                countAttempts(fixture.commandId());

        CommandResultResponse response =
                reportOutcome(
                        fixture,
                        successful
                );

        Command command =
                loadCommand(fixture.commandId());

        assertAll(
                () -> assertEquals(
                        1L,
                        initialAttemptCount
                ),

                () -> assertEquals(
                        initialAttemptCount,
                        countAttempts(fixture.commandId())
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        response.attemptNumber()
                )
        );
    }

    // ========================================================
    // P. Independent command isolation — 1 test
    // ========================================================

    @Test
    void shouldNotModifyAnotherCommandOnSameNode() {

        ClaimedFixture fixture =
                createClaimedCommand();

        var independentCommandId =
                createCommand(primaryNode);

        Command independentBefore =
                loadCommand(independentCommandId);

        reportSuccess(fixture);

        Command independentAfter =
                loadCommand(independentCommandId);

        assertAll(
                () -> assertEquals(
                        CommandStatus.PENDING,
                        independentAfter.getStatus()
                ),

                () -> assertEquals(
                        independentBefore.getVersion(),
                        independentAfter.getVersion()
                ),

                () -> assertEquals(
                        independentBefore.getUpdatedAt(),
                        independentAfter.getUpdatedAt()
                ),

                () -> assertNull(
                        independentAfter.getCompletedAt()
                ),

                () -> assertEquals(
                        0L,
                        countAttempts(independentCommandId)
                )
        );
    }

    // ========================================================
    // Q. Independent node isolation — 1 test
    // ========================================================

    @Test
    void shouldNotModifyAnotherNodesClaimedExecution() {

        ClaimedFixture primary =
                createClaimedCommand();

        NodeFixture secondaryNode =
                createNode(true);

        ClaimedFixture secondary =
                createClaimedCommand(
                        secondaryNode,
                        Duration.ofSeconds(30)
                );

        Command secondaryCommandBefore =
                loadCommand(secondary.commandId());

        CommandAttempt secondaryAttemptBefore =
                loadAttempt(secondary.attemptId());

        reportFailure(primary);

        assertStillClaimed(secondary);

        assertAll(
                () -> assertEquals(
                        secondaryCommandBefore.getVersion(),
                        loadCommand(secondary.commandId())
                                .getVersion()
                ),

                () -> assertEquals(
                        secondaryAttemptBefore.getVersion(),
                        loadAttempt(secondary.attemptId())
                                .getVersion()
                )
        );
    }

    // ========================================================
    // R. Committed result visibility — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldExposeCommittedResultToIndependentDatabaseRead(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultResponse response =
                reportOutcome(
                        fixture,
                        successful
                );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        String commandStatus =
                jdbc.queryForObject(
                        """
                        SELECT status
                        FROM commands
                        WHERE id = ?
                        """,
                        String.class,
                        fixture.commandId()
                );

        String attemptStatus =
                jdbc.queryForObject(
                        """
                        SELECT status
                        FROM command_attempts
                        WHERE id = ?
                        """,
                        String.class,
                        fixture.attemptId()
                );

        Long completedPairCount =
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM commands c
                        JOIN command_attempts a
                            ON a.command_id = c.id
                        WHERE c.id = ?
                          AND a.id = ?
                          AND c.completed_at IS NOT NULL
                          AND a.finished_at IS NOT NULL
                          AND c.completed_at = a.finished_at
                        """,
                        Long.class,
                        fixture.commandId(),
                        fixture.attemptId()
                );

        assertAll(
                () -> assertEquals(
                        response.commandStatus().name(),
                        commandStatus
                ),

                () -> assertEquals(
                        response.attemptStatus().name(),
                        attemptStatus
                ),

                () -> assertEquals(
                        1L,
                        completedPairCount.longValue()
                )
        );
    }

    // ========================================================
    // S. Persistence version advancement — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {
            true,
            false
    })
    void shouldAdvanceBothEntityVersionsAfterNewResult(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        long originalCommandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long originalAttemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        reportOutcome(
                fixture,
                successful
        );

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        originalCommandVersion + 1,
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalAttemptVersion + 1,
                        attempt.getVersion()
                )
        );
    }
}