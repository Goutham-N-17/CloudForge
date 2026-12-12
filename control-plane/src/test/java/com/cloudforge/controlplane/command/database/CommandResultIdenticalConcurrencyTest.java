package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;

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
class CommandResultIdenticalConcurrencyTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Concurrency configuration
    // ========================================================

    private static final int TWO_WORKERS = 2;

    private static final int FIVE_WORKERS = 5;

    private static final long BARRIER_TIMEOUT_SECONDS = 20;

    private static final long RESULT_TIMEOUT_SECONDS = 60;

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30;

    // ========================================================
    // B. Result request helper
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
    // C. Concurrent submission helper
    // ========================================================

    private List<CommandResultResponse> submitConcurrently(
            ClaimedFixture fixture,
            boolean successful,
            int workerCount
    ) throws Exception {

        assertTrue(workerCount >= 2);

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        // Every worker observes the same server timestamp.

        clock.advance(Duration.ofSeconds(5));

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        workerCount
                );

        CyclicBarrier barrier =
                new CyclicBarrier(
                        workerCount
                );

        List<Future<CommandResultResponse>> futures =
                new ArrayList<>();

        try {

            for (int index = 0;
                 index < workerCount;
                 index++) {

                futures.add(
                        executor.submit(() -> {

                            assertFalse(
                                    TransactionSynchronizationManager
                                            .isActualTransactionActive()
                            );

                            CommandResultRequest request =
                                    outcomeRequest(
                                            fixture,
                                            successful
                                    );

                            // Wait until every worker is
                            // ready to submit its result.

                            barrier.await(
                                    BARRIER_TIMEOUT_SECONDS,
                                    TimeUnit.SECONDS
                            );

                            CommandResultResponse response =
                                    report(
                                            fixture,
                                            request
                                    );

                            assertFalse(
                                    TransactionSynchronizationManager
                                            .isActualTransactionActive()
                            );

                            return response;
                        })
                );
            }

            List<CommandResultResponse> responses =
                    new ArrayList<>();

            long deadline =
                    System.nanoTime()
                            + TimeUnit.SECONDS.toNanos(
                                    RESULT_TIMEOUT_SECONDS
                            );

            for (Future<CommandResultResponse> future
                    : futures) {

                long remaining =
                        deadline - System.nanoTime();

                assertTrue(
                        remaining > 0,
                        "Concurrent submission deadline exceeded"
                );

                responses.add(
                        future.get(
                                remaining,
                                TimeUnit.NANOSECONDS
                        )
                );
            }

            return List.copyOf(responses);

        } finally {

            for (Future<CommandResultResponse> future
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
                    "Concurrent result workers did not terminate"
            );
        }
    }

    // ========================================================
    // D. Acknowledgement assertions
    // ========================================================

    private CommandResultResponse assertSingleAcceptance(
            List<CommandResultResponse> responses,
            int workerCount
    ) {

        assertEquals(
                workerCount,
                responses.size()
        );

        List<CommandResultResponse> accepted =
                responses.stream()
                        .filter(
                                CommandResultResponse
                                        ::isNewlyAccepted
                        )
                        .toList();

        long replayCount =
                responses.stream()
                        .filter(
                                CommandResultResponse
                                        ::idempotentReplay
                        )
                        .count();

        assertEquals(
                1,
                accepted.size(),
                "Exactly one submission must be newly accepted"
        );

        assertEquals(
                workerCount - 1L,
                replayCount,
                "All remaining submissions must be replays"
        );

        return accepted.getFirst();
    }

    private void assertEquivalentAcknowledgements(
            CommandResultResponse original,
            List<CommandResultResponse> responses
    ) {

        for (CommandResultResponse response
                : responses) {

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
                            response.idempotentReplay()
                    );

            assertEquals(
                    expected,
                    response
            );
        }
    }

    // ========================================================
    // E. Persisted outcome assertions
    // ========================================================

    private void assertPersistedOutcome(
            ClaimedFixture fixture,
            boolean successful,
            Instant expectedFinishedAt
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        CommandResultRequest request =
                outcomeRequest(
                        fixture,
                        successful
                );

        assertAll(
                () -> assertEquals(
                        successful
                                ? CommandStatus.SUCCEEDED
                                : CommandStatus.FAILED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        successful
                                ? CommandAttemptStatus.SUCCEEDED
                                : CommandAttemptStatus.FAILED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        expectedFinishedAt,
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        expectedFinishedAt,
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        expectedFinishedAt,
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        expectedFinishedAt,
                        attempt.getUpdatedAt()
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
                        fixture.attemptNumber(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        attempt.getAttemptNumber()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(
                                fixture.commandId()
                        )
                )
        );
    }

    private void assertSingleVersionAdvancement(
            ClaimedFixture fixture,
            long originalCommandVersion,
            long originalAttemptVersion
    ) {

        assertAll(
                () -> assertEquals(
                        originalCommandVersion + 1,
                        loadCommand(
                                fixture.commandId()
                        ).getVersion()
                ),

                () -> assertEquals(
                        originalAttemptVersion + 1,
                        loadAttempt(
                                fixture.attemptId()
                        ).getVersion()
                )
        );
    }

    // ========================================================
    // F. Concurrent identical submissions — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptExactlyOneOfTwoIdenticalSubmissions(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        TWO_WORKERS
                );

        CommandResultResponse accepted =
                assertSingleAcceptance(
                        responses,
                        TWO_WORKERS
                );

        assertAll(
                () -> assertEquals(
                        fixture.commandId(),
                        accepted.commandId()
                ),

                () -> assertEquals(
                        fixture.attemptId(),
                        accepted.attemptId()
                ),

                () -> assertEquals(
                        fixture.node().nodeId(),
                        accepted.nodeId()
                ),

                () -> assertEquals(
                        successful,
                        accepted.isSucceeded()
                ),

                () -> assertEquals(
                        !successful,
                        accepted.isFailed()
                )
        );
    }

    // ========================================================
    // G. Timestamp consistency — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnIdenticalCompletionTimestamps(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        TWO_WORKERS
                );

        CommandResultResponse accepted =
                assertSingleAcceptance(
                        responses,
                        TWO_WORKERS
                );

        assertEquals(
                now(),
                accepted.finishedAt()
        );

        assertEquivalentAcknowledgements(
                accepted,
                responses
        );

        assertEquals(
                accepted.finishedAt(),
                loadCommand(
                        fixture.commandId()
                ).getCompletedAt()
        );

        assertEquals(
                accepted.finishedAt(),
                loadAttempt(
                        fixture.attemptId()
                ).getFinishedAt()
        );
    }

    // ========================================================
    // H. Version advancement — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAdvanceBothEntityVersionsExactlyOnce(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        long commandVersion =
                loadCommand(
                        fixture.commandId()
                ).getVersion();

        long attemptVersion =
                loadAttempt(
                        fixture.attemptId()
                ).getVersion();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        TWO_WORKERS
                );

        assertSingleAcceptance(
                responses,
                TWO_WORKERS
        );

        assertSingleVersionAdvancement(
                fixture,
                commandVersion,
                attemptVersion
        );
    }

    // ========================================================
    // I. Persisted outcome consistency — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPersistOneConsistentTerminalOutcome(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        TWO_WORKERS
                );

        CommandResultResponse accepted =
                assertSingleAcceptance(
                        responses,
                        TWO_WORKERS
                );

        assertPersistedOutcome(
                fixture,
                successful,
                accepted.finishedAt()
        );
    }

    // ========================================================
    // J. Five concurrent submissions — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptOneResultFromFiveConcurrentSubmissions(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        long commandVersion =
                loadCommand(
                        fixture.commandId()
                ).getVersion();

        long attemptVersion =
                loadAttempt(
                        fixture.attemptId()
                ).getVersion();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        FIVE_WORKERS
                );

        CommandResultResponse accepted =
                assertSingleAcceptance(
                        responses,
                        FIVE_WORKERS
                );

        assertEquivalentAcknowledgements(
                accepted,
                responses
        );

        assertSingleVersionAdvancement(
                fixture,
                commandVersion,
                attemptVersion
        );

        assertPersistedOutcome(
                fixture,
                successful,
                accepted.finishedAt()
        );
    }

    // ========================================================
    // K. Replay after concurrent submissions — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldSupportLaterReplayWithoutAdditionalUpdates(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        List<CommandResultResponse> responses =
                submitConcurrently(
                        fixture,
                        successful,
                        TWO_WORKERS
                );

        CommandResultResponse accepted =
                assertSingleAcceptance(
                        responses,
                        TWO_WORKERS
                );

        long committedCommandVersion =
                loadCommand(
                        fixture.commandId()
                ).getVersion();

        long committedAttemptVersion =
                loadAttempt(
                        fixture.attemptId()
                ).getVersion();

        // Replay the committed result after both the
        // execution lease and command validity expire.

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        CommandResultResponse replay =
                report(
                        fixture,
                        outcomeRequest(
                                fixture,
                                successful
                        )
                );

        assertTrue(
                replay.idempotentReplay()
        );

        assertEquivalentAcknowledgements(
                accepted,
                List.of(replay)
        );

        assertAll(
                () -> assertEquals(
                        committedCommandVersion,
                        loadCommand(
                                fixture.commandId()
                        ).getVersion()
                ),

                () -> assertEquals(
                        committedAttemptVersion,
                        loadAttempt(
                                fixture.attemptId()
                        ).getVersion()
                )
        );

        assertPersistedOutcome(
                fixture,
                successful,
                accepted.finishedAt()
        );
    }
}