package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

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

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;

import java.util.ArrayList;
import java.util.List;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultConflictingConcurrencyTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Concurrency configuration
    // ========================================================

    private static final long BARRIER_TIMEOUT_SECONDS = 20;

    private static final long RESULT_TIMEOUT_SECONDS = 60;

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30;

    // ========================================================
    // B. Submission outcome
    // ========================================================

    private record SubmissionOutcome(
            CommandResultRequest request,
            CommandResultResponse response,
            CommandResultRejectionReason rejectionReason
    ) {

        boolean newlyAccepted() {

            return response != null
                    && response.isNewlyAccepted();
        }

        boolean replayed() {

            return response != null
                    && response.idempotentReplay();
        }

        boolean rejected() {

            return rejectionReason != null;
        }
    }

    // ========================================================
    // C. Individual submission
    // ========================================================

    private SubmissionOutcome submit(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) {

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        try {

            CommandResultResponse response =
                    report(fixture, request);

            return new SubmissionOutcome(
                    request,
                    response,
                    null
            );

        } catch (CommandResultRejectedException exception) {

            return new SubmissionOutcome(
                    request,
                    null,
                    exception.reason()
            );

        } finally {

            assertFalse(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );
        }
    }

    // ========================================================
    // D. Concurrent submission helper
    // ========================================================

    private List<SubmissionOutcome> submitConcurrently(
            ClaimedFixture fixture,
            List<CommandResultRequest> requests
    ) throws Exception {

        assertTrue(requests.size() >= 2);

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        clock.advance(Duration.ofSeconds(5));

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        requests.size()
                );

        CyclicBarrier barrier =
                new CyclicBarrier(requests.size());

        List<Future<SubmissionOutcome>> futures =
                new ArrayList<>();

        try {

            for (CommandResultRequest request
                    : requests) {

                futures.add(
                        executor.submit(() -> {

                            barrier.await(
                                    BARRIER_TIMEOUT_SECONDS,
                                    TimeUnit.SECONDS
                            );

                            return submit(
                                    fixture,
                                    request
                            );
                        })
                );
            }

            List<SubmissionOutcome> outcomes =
                    new ArrayList<>();

            long deadline =
                    System.nanoTime()
                            + TimeUnit.SECONDS.toNanos(
                                    RESULT_TIMEOUT_SECONDS
                            );

            for (Future<SubmissionOutcome> future
                    : futures) {

                long remaining =
                        deadline - System.nanoTime();

                assertTrue(
                        remaining > 0,
                        "Concurrent submission deadline exceeded"
                );

                outcomes.add(
                        future.get(
                                remaining,
                                TimeUnit.NANOSECONDS
                        )
                );
            }

            return List.copyOf(outcomes);

        } finally {

            for (Future<SubmissionOutcome> future
                    : futures) {

                if (!future.isDone()) {

                    future.cancel(true);
                }
            }

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            SHUTDOWN_TIMEOUT_SECONDS,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent workers did not terminate"
            );
        }
    }

    // ========================================================
    // E. Compare execution outcomes
    // ========================================================

    private boolean identicalResult(
            CommandResultRequest first,
            CommandResultRequest second
    ) {

        return first.status() == second.status()

                && java.util.Objects.equals(
                        first.result(),
                        second.result()
                )

                && java.util.Objects.equals(
                        first.errorCode(),
                        second.errorCode()
                )

                && java.util.Objects.equals(
                        first.errorMessage(),
                        second.errorMessage()
                );
    }

    // ========================================================
    // F. Acknowledgement verification
    // ========================================================

    private void assertReplay(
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

        assertEquals(expected, replay);

        assertTrue(replay.idempotentReplay());

        assertFalse(replay.isNewlyAccepted());
    }

    private SubmissionOutcome assertSingleWinner(
            List<SubmissionOutcome> outcomes
    ) {

        List<SubmissionOutcome> winners =
                outcomes.stream()
                        .filter(
                                SubmissionOutcome
                                        ::newlyAccepted
                        )
                        .toList();

        assertEquals(
                1,
                winners.size(),
                "Exactly one result must be newly accepted"
        );

        SubmissionOutcome winner =
                winners.getFirst();

        assertNotNull(winner.response());

        assertNull(winner.rejectionReason());

        assertEquals(
                now(),
                winner.response().finishedAt()
        );

        int expectedReplays = 0;

        int expectedConflicts = 0;

        for (SubmissionOutcome outcome
                : outcomes) {

            if (outcome == winner) {

                continue;
            }

            if (identicalResult(
                    winner.request(),
                    outcome.request()
            )) {

                expectedReplays++;

                assertTrue(outcome.replayed());

                assertFalse(outcome.rejected());

                assertReplay(
                        winner.response(),
                        outcome.response()
                );

            } else {

                expectedConflicts++;

                assertTrue(outcome.rejected());

                assertNull(outcome.response());

                assertEquals(
                        CommandResultRejectionReason
                                .RESULT_MISMATCH,
                        outcome.rejectionReason()
                );
            }
        }

        assertEquals(
                expectedReplays,
                outcomes.stream()
                        .filter(
                                SubmissionOutcome::replayed
                        )
                        .count()
        );

        assertEquals(
                expectedConflicts,
                outcomes.stream()
                        .filter(
                                SubmissionOutcome::rejected
                        )
                        .count()
        );

        assertEquals(
                outcomes.size(),
                1 + expectedReplays + expectedConflicts
        );

        assertTrue(
                expectedConflicts >= 1,
                "The test must include conflicting results"
        );

        return winner;
    }

    // ========================================================
    // G. Verify persisted winning outcome
    // ========================================================

    private void assertPersistedWinner(
            ClaimedFixture fixture,
            SubmissionOutcome winner,
            long originalCommandVersion,
            long originalAttemptVersion
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        CommandResultRequest request =
                winner.request();

        CommandResultResponse response =
                winner.response();

        boolean successful =
                request.status()
                        == CommandAttemptStatus.SUCCEEDED;

        CommandStatus expectedCommandStatus =
                successful
                        ? CommandStatus.SUCCEEDED
                        : CommandStatus.FAILED;

        CommandAttemptStatus expectedAttemptStatus =
                successful
                        ? CommandAttemptStatus.SUCCEEDED
                        : CommandAttemptStatus.FAILED;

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
                        expectedCommandStatus,
                        command.getStatus()
                ),

                () -> assertEquals(
                        expectedAttemptStatus,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        request.result(),
                        attempt.getResult()
                ),

                () -> assertEquals(
                        request.errorCode(),
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        request.errorMessage(),
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        response.finishedAt(),
                        attempt.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalCommandVersion + 1,
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalAttemptVersion + 1,
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        attempt.getAttemptNumber()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    // ========================================================
    // H. Combined race verification
    // ========================================================

    private SubmissionOutcome verifyRace(
            ClaimedFixture fixture,
            List<CommandResultRequest> requests
    ) throws Exception {

        long commandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long attemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        List<SubmissionOutcome> outcomes =
                submitConcurrently(
                        fixture,
                        requests
                );

        assertEquals(
                requests.size(),
                outcomes.size()
        );

        SubmissionOutcome winner =
                assertSingleWinner(outcomes);

        assertPersistedWinner(
                fixture,
                winner,
                commandVersion,
                attemptVersion
        );

        return winner;
    }

    // ========================================================
    // I. Success versus failure — 1 test
    // ========================================================

    @Test
    void shouldRejectConflictingSuccessAndFailure()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        verifyRace(
                fixture,
                List.of(
                        successRequest(fixture),
                        failedRequest(fixture)
                )
        );
    }

    // ========================================================
    // J. Different error codes — 1 test
    // ========================================================

    @Test
    void shouldRejectConcurrentDifferentErrorCodes()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        verifyRace(
                fixture,
                List.of(
                        failedRequest(
                                fixture,
                                "ERROR_A",
                                "Execution failed"
                        ),

                        failedRequest(
                                fixture,
                                "ERROR_B",
                                "Execution failed"
                        )
                )
        );
    }

    // ========================================================
    // K. Different error messages — 1 test
    // ========================================================

    @Test
    void shouldRejectConcurrentDifferentErrorMessages()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        verifyRace(
                fixture,
                List.of(
                        failedRequest(
                                fixture,
                                "EXECUTION_FAILED",
                                "Failure message A"
                        ),

                        failedRequest(
                                fixture,
                                "EXECUTION_FAILED",
                                "Failure message B"
                        )
                )
        );
    }

    // ========================================================
    // L. Null versus non-null error message — 1 test
    // ========================================================

    @Test
    void shouldRejectConcurrentOptionalMessageMismatch()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        verifyRace(
                fixture,
                List.of(
                        failedRequest(
                                fixture,
                                "EXECUTION_FAILED",
                                null
                        ),

                        failedRequest(
                                fixture,
                                "EXECUTION_FAILED",
                                "Execution failed"
                        )
                )
        );
    }

    // ========================================================
    // M. Three distinct results — 1 test
    // ========================================================

    @Test
    void shouldAcceptOnlyOneOfThreeDistinctResults()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        verifyRace(
                fixture,
                List.of(
                        successRequest(fixture),

                        failedRequest(
                                fixture,
                                "ERROR_A",
                                "Execution failed"
                        ),

                        failedRequest(
                                fixture,
                                "ERROR_B",
                                "Execution failed"
                        )
                )
        );
    }

    // ========================================================
    // N. Mixed identical and conflicting results — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldDistinguishReplaysFromConflictingSubmissions(
            boolean majoritySuccessful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        List<CommandResultRequest> requests =
                new ArrayList<>();

        for (int index = 0; index < 3; index++) {

            requests.add(
                    majoritySuccessful
                            ? successRequest(fixture)
                            : failedRequest(fixture)
            );
        }

        for (int index = 0; index < 2; index++) {

            requests.add(
                    majoritySuccessful
                            ? failedRequest(fixture)
                            : successRequest(fixture)
            );
        }

        verifyRace(fixture, requests);
    }

    // ========================================================
    // O. Replay of winning outcome after expiration — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreserveWinningResultAfterExpiredReplay(
            boolean differentFailureCodes
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest first =
                differentFailureCodes

                        ? failedRequest(
                                fixture,
                                "ERROR_A",
                                "Execution failed"
                        )

                        : successRequest(fixture);

        CommandResultRequest second =
                differentFailureCodes

                        ? failedRequest(
                                fixture,
                                "ERROR_B",
                                "Execution failed"
                        )

                        : failedRequest(fixture);

        long originalCommandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long originalAttemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        SubmissionOutcome winner =
                verifyRace(
                        fixture,
                        List.of(first, second)
                );

        CommandResultRequest losingRequest =
                identicalResult(
                        winner.request(),
                        first
                )

                        ? second

                        : first;

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        // The original committed result remains replayable.

        CommandResultResponse replay =
                report(
                        fixture,
                        winner.request()
                );

        assertReplay(
                winner.response(),
                replay
        );

        // Expiration must not make a conflicting result valid.

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,

                        () -> report(
                                fixture,
                                losingRequest
                        )
                );

        assertEquals(
                CommandResultRejectionReason
                        .RESULT_MISMATCH,
                exception.reason()
        );

        // Neither the replay nor the conflicting submission
        // may modify the committed execution result.

        assertPersistedWinner(
                fixture,
                winner,
                originalCommandVersion,
                originalAttemptVersion
        );
    }
}