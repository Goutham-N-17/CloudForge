package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;
import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityException;
import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityReason;
import com.cloudforge.agent.command.execution.CommandOutcomeUnknownException;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.agent.identity.AgentIdentity;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import java.net.URI;

import java.time.Duration;
import java.time.Instant;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicInteger;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;


class CommandPollingLoopTest {

    // ========================================================
    // A. Deterministic test fixtures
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

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant NOW =
            Instant.parse("2026-12-12T10:00:05Z");

    private static final Duration IDLE_INTERVAL =
            Duration.ofSeconds(2);

    // ========================================================
    // B. Test dependencies
    // ========================================================

    private AgentIdentity identity;

    private CommandPollingLoop.CommandCycle cycle;

    private CommandPollingLoop.Sleeper sleeper;

    private List<String> logs;

    private CommandPollingLoop loop;

    // ========================================================
    // C. Fixture initialization
    // ========================================================

    @BeforeEach
    void setUp() {

        identity = new AgentIdentity(

                1,

                URI.create(
                        "http://127.0.0.1:8080"
                ),

                NODE_ID,

                "test-node",

                1L,

                CREDENTIAL,

                10,

                NOW.minusSeconds(60)
        );

        cycle =
                mock(
                        CommandPollingLoop.CommandCycle.class
                );

        sleeper =
                mock(
                        CommandPollingLoop.Sleeper.class
                );

        logs = new ArrayList<>();

        loop = new CommandPollingLoop(

                identity,

                cycle,

                IDLE_INTERVAL,

                sleeper,

                logs::add
        );
    }

    // ========================================================
    // D. Reusable fixture helpers
    // ========================================================

    private CommandProcessingResult completedResult(

            boolean successful,

            boolean replay

    ) {

        AgentCommandResultResponse acknowledgement =
                new AgentCommandResultResponse(

                        COMMAND_ID,

                        ATTEMPT_ID,

                        NODE_ID,

                        1L,

                        successful
                                ? CommandStatus.SUCCEEDED
                                : CommandStatus.FAILED,

                        successful
                                ? CommandAttemptStatus.SUCCEEDED
                                : CommandAttemptStatus.FAILED,

                        1,

                        NOW,

                        replay
                );

        return CommandProcessingResult.acknowledged(
                acknowledgement
        );
    }

    private void assertTerminated() {

        assertTrue(loop.hasStarted());

        assertFalse(loop.isRunning());

        assertTrue(
                logs.contains(
                        "Command polling loop started"
                )
        );

        assertTrue(
                logs.contains(
                        "Command polling loop stopped"
                )
        );
    }

    private String combinedLogs() {

        return String.join(
                "\n",
                logs
        );
    }

    // ========================================================
    // E. Constructor validation — 8 tests
    // ========================================================

    @Test
    void shouldRejectNullIdentity() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        null,
                        cycle,
                        IDLE_INTERVAL,
                        sleeper,
                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullCommandCycle() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        identity,
                        null,
                        IDLE_INTERVAL,
                        sleeper,
                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullPollingInterval() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        identity,
                        cycle,
                        null,
                        sleeper,
                        logs::add
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void shouldRejectNonPositivePollingInterval(
            long milliseconds
    ) {

        assertThrowsExactly(

                IllegalArgumentException.class,

                () -> new CommandPollingLoop(
                        identity,
                        cycle,
                        Duration.ofMillis(milliseconds),
                        sleeper,
                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullSleeper() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        identity,
                        cycle,
                        IDLE_INTERVAL,
                        null,
                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullLogger() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        identity,
                        cycle,
                        IDLE_INTERVAL,
                        sleeper,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullProcessorInDefaultConstructor() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandPollingLoop(
                        identity,
                        (CommandProcessor) null,
                        logs::add
                )
        );
    }

    // ========================================================
    // F. Initial state and configuration — 3 tests
    // ========================================================

    @Test
    void shouldInitiallyBeStoppedAndNotStarted() {

        assertFalse(loop.hasStarted());

        assertFalse(loop.isRunning());
    }

    @Test
    void shouldPreserveConfiguredIdleInterval() {

        Duration customInterval =
                Duration.ofMillis(750);

        CommandPollingLoop customLoop =
                new CommandPollingLoop(

                        identity,

                        cycle,

                        customInterval,

                        sleeper,

                        logs::add
                );

        assertEquals(

                customInterval,

                customLoop.idlePollInterval()
        );
    }

    @Test
    void shouldUseTwoSecondDefaultInterval() {

        CommandProcessor processor =
                mock(CommandProcessor.class);

        CommandPollingLoop defaultLoop =
                new CommandPollingLoop(

                        identity,

                        processor,

                        logs::add
                );

        assertEquals(

                Duration.ofSeconds(2),

                defaultLoop.idlePollInterval()
        );

        assertEquals(

                Duration.ofSeconds(2),

                CommandPollingLoop
                        .DEFAULT_IDLE_POLL_INTERVAL
        );
    }

    // ========================================================
    // G. Idle polling behavior — 4 tests
    // ========================================================

    @Test
    void shouldSleepAfterIdleResult()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(
                CommandProcessingResult.idle()
        );

        doThrow(
                new InterruptedException("Stop test")
        ).when(sleeper).sleep(IDLE_INTERVAL);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(cycle).process(
                same(identity)
        );

        verify(sleeper).sleep(
                IDLE_INTERVAL
        );

        assertTerminated();
    }

    @Test
    void shouldPollAgainAfterIdleDelay()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                CommandProcessingResult.idle(),

                CommandProcessingResult.idle()

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(
                cycle,
                times(3)
        ).process(
                same(identity)
        );

        verify(
                sleeper,
                times(2)
        ).sleep(IDLE_INTERVAL);

        assertTerminated();
    }

    @Test
    void shouldUseCustomIdleDelayDuringExecution()
            throws Exception {

        Duration customInterval =
                Duration.ofMillis(250);

        CommandPollingLoop customLoop =
                new CommandPollingLoop(

                        identity,

                        cycle,

                        customInterval,

                        sleeper,

                        logs::add
                );

        when(
                cycle.process(same(identity))
        ).thenReturn(
                CommandProcessingResult.idle()
        );

        doThrow(
                new InterruptedException("Stop test")
        ).when(sleeper).sleep(customInterval);

        assertThrowsExactly(

                InterruptedException.class,

                customLoop::run
        );

        verify(sleeper).sleep(
                customInterval
        );

        verifyNoMoreInteractions(sleeper);

        assertFalse(customLoop.isRunning());
    }

    @Test
    void shouldAlternateProcessingAndIdleSleepInOrder()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                CommandProcessingResult.idle(),

                CommandProcessingResult.idle()

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        var order =
                inOrder(cycle, sleeper);

        order.verify(cycle).process(
                same(identity)
        );

        order.verify(sleeper).sleep(
                IDLE_INTERVAL
        );

        order.verify(cycle).process(
                same(identity)
        );

        order.verify(sleeper).sleep(
                IDLE_INTERVAL
        );

        order.verify(cycle).process(
                same(identity)
        );

        order.verifyNoMoreInteractions();

        assertTerminated();
    }

    // ========================================================
    // H. Acknowledged execution behavior — 7 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldContinueAfterAcknowledgedSuccess(
            boolean replay
    ) throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                completedResult(true, replay)

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(
                cycle,
                times(2)
        ).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "status=SUCCEEDED"
                )
        );

        assertTrue(
                combinedLogs().contains(
                        "idempotentReplay=" + replay
                )
        );

        assertTerminated();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldContinueAfterAcknowledgedFailure(
            boolean replay
    ) throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                completedResult(false, replay)

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(
                cycle,
                times(2)
        ).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "status=FAILED"
                )
        );

        assertTerminated();
    }

    @Test
    void shouldProcessSuccessFailureAndIdleSequentially()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                completedResult(true, false),

                completedResult(false, false),

                CommandProcessingResult.idle()
        );

        doThrow(
                new InterruptedException("Stop test")
        ).when(sleeper).sleep(IDLE_INTERVAL);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(
                cycle,
                times(3)
        ).process(
                same(identity)
        );

        verify(sleeper).sleep(
                IDLE_INTERVAL
        );

        assertTrue(
                combinedLogs().contains(
                        "status=SUCCEEDED"
                )
        );

        assertTrue(
                combinedLogs().contains(
                        "status=FAILED"
                )
        );

        assertTerminated();
    }

    @Test
    void shouldLogSafeAcknowledgementIdentifiers()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                completedResult(true, false)

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        String output =
                combinedLogs();

        assertAll(

                () -> assertTrue(
                        output.contains(
                                "commandId=" + COMMAND_ID
                        )
                ),

                () -> assertTrue(
                        output.contains(
                                "attemptId=" + ATTEMPT_ID
                        )
                ),

                () -> assertTrue(
                        output.contains(
                                "attemptNumber=1"
                        )
                ),

                () -> assertTrue(
                        output.contains(
                                "idempotentReplay=false"
                        )
                ),

                () -> assertFalse(
                        output.contains(CREDENTIAL)
                )
        );
    }

    @Test
    void shouldLogExactlyOneAcknowledgementPerCompletedCycle()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(

                completedResult(true, false),

                completedResult(false, false)

        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        long acknowledgementLogs =
                logs.stream()

                        .filter(message ->
                                message.startsWith(
                                        "Command result acknowledged"
                                )
                        )

                        .count();

        assertEquals(
                2L,
                acknowledgementLogs
        );
    }

    // ========================================================
    // I. Permanent claim failures
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandClaimFailureReason.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR",
                    "CLAIM_CONFLICT"
            }
    )
    void shouldTerminateOnClaimFailure(
            CommandClaimFailureReason reason
    ) throws Exception {

        CommandClaimException failure =
                new CommandClaimException(reason);

        when(
                cycle.process(same(identity))
        ).thenThrow(failure);

        CommandClaimException observed =
                assertThrowsExactly(

                        CommandClaimException.class,

                        loop::run
                );

        assertSame(failure, observed);

        verify(
                cycle,
                times(1)
        ).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "stage=CLAIM"
                )
        );

        assertTrue(
                combinedLogs().contains(
                        "reason=" + reason
                )
        );

        assertTrue(
                combinedLogs().contains(

                        "allocationUncertain="

                                + failure
                                        .isAllocationOutcomeUncertain()
                )
        );

        assertTerminated();
    }

    // ========================================================
    // J. Permanent result failures
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandResultFailureReason.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR",
                    "RESULT_CONFLICT"
            }
    )
    void shouldTerminateOnResultSubmissionFailure(
            CommandResultFailureReason reason
    ) throws Exception {

        CommandResultException failure =
                new CommandResultException(reason);

        when(
                cycle.process(same(identity))
        ).thenThrow(failure);

        CommandResultException observed =
                assertThrowsExactly(

                        CommandResultException.class,

                        loop::run
                );

        assertSame(failure, observed);

        verify(
                cycle,
                times(1)
        ).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "stage=RESULT"
                )
        );

        assertTrue(
                combinedLogs().contains(
                        "reason=" + reason
                )
        );

        assertTrue(
                combinedLogs().contains(

                        "submissionUncertain="

                                + failure
                                        .isSubmissionOutcomeUncertain()
                )
        );

        assertTerminated();
    }

    // ========================================================
    // K. Assignments of another identity
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandExecutionIneligibilityReason.class,
            names = {
                    "NODE_ID_MISMATCH",
                    "REGISTRATION_EPOCH_MISMATCH"
            }
    )
    void shouldTerminateOnIneligibleAssignment(
            CommandExecutionIneligibilityReason reason
    ) throws Exception {

        CommandExecutionIneligibilityException failure =
                new CommandExecutionIneligibilityException(
                        reason
                );

        when(
                cycle.process(same(identity))
        ).thenThrow(failure);

        CommandExecutionIneligibilityException observed =
                assertThrowsExactly(

                        CommandExecutionIneligibilityException.class,

                        loop::run
                );

        assertSame(failure, observed);

        verify(
                cycle,
                times(1)
        ).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "stage=ELIGIBILITY"
                )
        );

        assertTrue(
                combinedLogs().contains(
                        "reason=" + reason
                )
        );

        assertTerminated();
    }

    // ========================================================
    // L. Unexpected failures — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullProcessingResult()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenReturn(null);

        assertThrowsExactly(

                NullPointerException.class,

                loop::run
        );

        verify(cycle).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                combinedLogs().contains(
                        "stage=INTERNAL"
                )
        );

        assertTerminated();
    }

    @Test
    void shouldPropagateUnexpectedRuntimeException()
            throws Exception {

        IllegalStateException failure =
                new IllegalStateException(
                        "Synthetic internal failure"
                );

        when(
                cycle.process(same(identity))
        ).thenThrow(failure);

        assertSame(

                failure,

                assertThrowsExactly(

                        IllegalStateException.class,

                        loop::run
                )
        );

        verify(cycle).process(
                same(identity)
        );

        verifyNoInteractions(sleeper);

        assertTerminated();
    }

    @Test
    void shouldNotLogSensitiveRuntimeExceptionMessage()
            throws Exception {

        String sensitiveMessage =
                "SYNTHETIC_PRIVATE_PAYLOAD_" + CREDENTIAL;

        when(
                cycle.process(same(identity))
        ).thenThrow(

                new IllegalStateException(
                        sensitiveMessage
                )
        );

        assertThrowsExactly(

                IllegalStateException.class,

                loop::run
        );

        String output =
                combinedLogs();

        assertFalse(
                output.contains(sensitiveMessage)
        );

        assertFalse(
                output.contains(CREDENTIAL)
        );

        assertTrue(
                output.contains("stage=INTERNAL")
        );
    }

    // ========================================================
    // M. Interruption handling — 5 tests
    // ========================================================

    @Test
    void shouldRejectPreInterruptedStartup()
            throws Exception {

        try {

            Thread.currentThread().interrupt();

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            assertFalse(loop.hasStarted());

            assertFalse(loop.isRunning());

            verifyNoInteractions(cycle, sleeper);

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPropagateProcessingInterruption()
            throws Exception {

        InterruptedException interruption =
                new InterruptedException(
                        "Synthetic processing interruption"
                );

        when(
                cycle.process(same(identity))
        ).thenThrow(interruption);

        assertSame(

                interruption,

                assertThrowsExactly(

                        InterruptedException.class,

                        loop::run
                )
        );

        verifyNoInteractions(sleeper);

        assertTerminated();
    }

    @Test
    void shouldPropagateSleepInterruption()
            throws Exception {

        InterruptedException interruption =
                new InterruptedException(
                        "Synthetic idle interruption"
                );

        when(
                cycle.process(same(identity))
        ).thenReturn(
                CommandProcessingResult.idle()
        );

        doThrow(interruption)

                .when(sleeper)

                .sleep(IDLE_INTERVAL);

        assertSame(

                interruption,

                assertThrowsExactly(

                        InterruptedException.class,

                        loop::run
                )
        );

        verify(cycle).process(
                same(identity)
        );

        assertTerminated();
    }

    @Test
    void shouldNotSleepWhenInterruptedAfterIdleResult()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenAnswer(invocation -> {

            Thread.currentThread().interrupt();

            return CommandProcessingResult.idle();
        });

        try {

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            verifyNoInteractions(sleeper);

            verify(cycle).process(
                    same(identity)
            );

            assertTerminated();

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldNotPollAgainWhenInterruptedAfterAcknowledgement()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenAnswer(invocation -> {

            Thread.currentThread().interrupt();

            return completedResult(
                    true,
                    false
            );
        });

        try {

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            verify(
                    cycle,
                    times(1)
            ).process(
                    same(identity)
            );

            verifyNoInteractions(sleeper);

            assertTerminated();

        } finally {

            Thread.interrupted();
        }
    }

    // ========================================================
    // N. Restart protection — 2 tests
    // ========================================================

    @Test
    void shouldRejectRestartAfterInterruption()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenThrow(
                new InterruptedException("Stop test")
        );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        assertThrowsExactly(

                IllegalStateException.class,

                loop::run
        );

        verify(
                cycle,
                times(1)
        ).process(
                same(identity)
        );

        assertTerminated();
    }

    @Test
    void shouldRejectRestartAfterFailedSubmission()
            throws Exception {

        when(
                cycle.process(same(identity))
        ).thenThrow(

                new CommandResultException(
                        CommandResultFailureReason
                                .AUTHENTICATION_FAILED
                )
        );

        assertThrowsExactly(

                CommandResultException.class,

                loop::run
        );

        assertThrowsExactly(

                IllegalStateException.class,

                loop::run
        );

        verify(
                cycle,
                times(1)
        ).process(
                same(identity)
        );

        assertTerminated();
    }

    // ========================================================
    // O. Concurrent startup protection — 1 test
    // ========================================================

    @Test
    void shouldRejectSecondRunWhileWorkerIsActive()
            throws Exception {

        CountDownLatch entered =
                new CountDownLatch(1);

        CountDownLatch release =
                new CountDownLatch(1);

        when(
                cycle.process(same(identity))
        ).thenAnswer(invocation -> {

            entered.countDown();

            if (!release.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Polling test timed out"
                );
            }

            throw new InterruptedException(
                    "Stop test"
            );
        });

        ExecutorService workers =
                Executors.newSingleThreadExecutor();

        try {

            Future<Throwable> active =
                    workers.submit(() -> {

                        try {

                            loop.run();

                            return null;

                        } catch (Exception exception) {

                            return exception;
                        }
                    });

            assertTrue(
                    entered.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(loop.hasStarted());

            assertTrue(loop.isRunning());

            assertThrowsExactly(

                    IllegalStateException.class,

                    loop::run
            );

            assertTrue(loop.isRunning());

            release.countDown();

            assertInstanceOf(

                    InterruptedException.class,

                    active.get(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            verify(
                    cycle,
                    times(1)
            ).process(
                    same(identity)
            );

            assertTerminated();

        } finally {

            release.countDown();

            workers.shutdownNow();

            assertTrue(
                    workers.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    // ========================================================
    // P. Actual worker interruption — 1 test
    // ========================================================

    @Test
    void shouldStopWhenActiveWorkerThreadIsInterrupted()
            throws Exception {

        CountDownLatch entered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicInteger interruptions =
                new AtomicInteger();

        when(
                cycle.process(same(identity))
        ).thenAnswer(invocation -> {

            entered.countDown();

            blocker.await();

            return CommandProcessingResult.idle();
        });

        Thread worker =
                new Thread(() -> {

                    try {

                        loop.run();

                    } catch (InterruptedException exception) {

                        interruptions.incrementAndGet();

                        Thread.currentThread().interrupt();

                    } catch (Exception exception) {

                        throw new AssertionError(exception);
                    }

                }, "command-polling-test-worker");

        try {

            worker.start();

            assertTrue(
                    entered.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(loop.isRunning());

            worker.interrupt();

            worker.join(10_000);

            assertFalse(worker.isAlive());

            assertEquals(
                    1,
                    interruptions.get()
            );

            verify(
                    cycle,
                    times(1)
            ).process(
                    same(identity)
            );

            verifyNoInteractions(sleeper);

            assertTerminated();

        } finally {

            blocker.countDown();

            worker.interrupt();

            worker.join(10_000);

            assertFalse(worker.isAlive());
        }
    }

    // ========================================================
    // P. Temporary failures
    // ========================================================

    static Stream<Exception> temporaryFailures() {

        return Stream.of(

                Stream.of(
                        CommandClaimFailureReason.TRANSPORT_FAILURE,
                        CommandClaimFailureReason.REQUEST_TIMEOUT,
                        CommandClaimFailureReason.RATE_LIMITED,
                        CommandClaimFailureReason.SERVER_ERROR,
                        CommandClaimFailureReason.CLAIM_CONFLICT
                ).map(CommandClaimException::new),

                Stream.of(
                        CommandResultFailureReason.TRANSPORT_FAILURE,
                        CommandResultFailureReason.REQUEST_TIMEOUT,
                        CommandResultFailureReason.RATE_LIMITED,
                        CommandResultFailureReason.SERVER_ERROR,
                        CommandResultFailureReason.RESULT_CONFLICT
                ).map(CommandResultException::new),

                Stream.of(
                        CommandExecutionIneligibilityReason
                                .CLAIM_TIMESTAMP_IN_FUTURE,
                        CommandExecutionIneligibilityReason
                                .COMMAND_EXPIRED,
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED,
                        CommandExecutionIneligibilityReason
                                .INSUFFICIENT_LEASE_TIME
                ).map(CommandExecutionIneligibilityException::new),

                Stream.of(new CommandOutcomeUnknownException(
                        "OPERATION_TIMED_OUT"
                ))

        ).flatMap(failures -> failures);
    }

    @ParameterizedTest
    @MethodSource("temporaryFailures")
    void shouldContinueAfterTemporaryFailure(Exception failure)
            throws Exception {

        when(cycle.process(same(identity)))
                .thenThrow(failure)
                .thenReturn(completedResult(true, false))
                .thenThrow(new InterruptedException());

        assertThrows(InterruptedException.class, loop::run);

        verify(cycle, times(3)).process(same(identity));
        verify(sleeper).sleep(Duration.ofSeconds(2));
        assertTrue(combinedLogs().contains(
                "Command processing failed temporarily"
        ));
        assertTrue(combinedLogs().contains(
                "Command result acknowledged"
        ));
        assertTerminated();
    }

    @Test
    void shouldIncreaseDelayUntilNextSuccessfulCycle()
            throws Exception {

        CommandClaimException failure = new CommandClaimException(
                CommandClaimFailureReason.TRANSPORT_FAILURE
        );

        when(cycle.process(same(identity)))
                .thenThrow(failure, failure, failure)
                .thenReturn(completedResult(true, false))
                .thenThrow(failure)
                .thenThrow(new InterruptedException());

        assertThrows(InterruptedException.class, loop::run);

        InOrder order = inOrder(sleeper);
        order.verify(sleeper).sleep(Duration.ofSeconds(2));
        order.verify(sleeper).sleep(Duration.ofSeconds(4));
        order.verify(sleeper).sleep(Duration.ofSeconds(8));
        order.verify(sleeper).sleep(Duration.ofSeconds(2));
        order.verifyNoMoreInteractions();
    }
}
