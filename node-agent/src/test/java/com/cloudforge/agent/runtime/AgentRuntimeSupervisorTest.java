package com.cloudforge.agent.runtime;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;
import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityException;
import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import java.util.List;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AgentRuntimeSupervisorTest {

    // ========================================================
    // A. Shared test configuration
    // ========================================================

    private static final long WAIT_SECONDS = 5;

    private static final long JOIN_MILLISECONDS = 10_000;

    private final List<String> logs =
            new CopyOnWriteArrayList<>();

    private static final AgentRuntimeSupervisor.Worker
            EMPTY_WORKER = () -> {};

    // ========================================================
    // B. Test synchronization helpers
    // ========================================================

    private static void await(
            CountDownLatch latch
    ) throws InterruptedException {

        assertTrue(

                latch.await(
                        WAIT_SECONDS,
                        TimeUnit.SECONDS
                ),

                "Timed out waiting for worker coordination"
        );
    }

    private static AgentRuntimeSupervisor.Worker
            blockingWorker(

                    CountDownLatch entered,

                    CountDownLatch release,

                    AtomicBoolean exited

    ) {

        return () -> {

            try {

                entered.countDown();

                release.await();

            } finally {

                exited.set(true);
            }
        };
    }

    private AgentRuntimeSupervisor createSupervisor(

            AgentRuntimeSupervisor.Worker heartbeat,

            AgentRuntimeSupervisor.Worker command

    ) {

        return new AgentRuntimeSupervisor(

                heartbeat,

                command,

                logs::add
        );
    }

    private void assertStopped(
            AgentRuntimeSupervisor supervisor
    ) {

        assertAll(

                () -> assertTrue(
                        supervisor.hasStarted()
                ),

                () -> assertFalse(
                        supervisor.isRunning()
                ),

                () -> assertTrue(
                        supervisor.isStopping()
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
    // C. Asynchronous supervisor test harness
    // ========================================================

    private static final class RunningRuntime
            implements AutoCloseable {

        private final AtomicReference<Throwable> failure =
                new AtomicReference<>();

        private final AtomicBoolean interruptedOnExit =
                new AtomicBoolean(false);

        private final Thread supervisorThread;

        private RunningRuntime(
                AgentRuntimeSupervisor supervisor
        ) {

            supervisorThread = new Thread(() -> {

                try {

                    supervisor.run();

                } catch (Throwable exception) {

                    failure.set(exception);

                } finally {

                    interruptedOnExit.set(
                            Thread.currentThread()
                                    .isInterrupted()
                    );
                }

            }, "runtime-test-supervisor");

            supervisorThread.start();
        }

        private void interrupt() {

            supervisorThread.interrupt();
        }

        private boolean isAlive() {

            return supervisorThread.isAlive();
        }

        private Throwable awaitTermination()
                throws InterruptedException {

            supervisorThread.join(
                    JOIN_MILLISECONDS
            );

            assertFalse(

                    supervisorThread.isAlive(),

                    "Supervisor failed to terminate"
            );

            return failure.get();
        }

        @Override
        public void close()
                throws InterruptedException {

            supervisorThread.interrupt();

            supervisorThread.join(
                    JOIN_MILLISECONDS
            );

            assertFalse(

                    supervisorThread.isAlive(),

                    "Supervisor leaked its application thread"
            );
        }
    }

    // ========================================================
    // D. Constructor validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullHeartbeatWorker() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new AgentRuntimeSupervisor(

                        null,

                        EMPTY_WORKER,

                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullCommandWorker() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new AgentRuntimeSupervisor(

                        EMPTY_WORKER,

                        null,

                        logs::add
                )
        );
    }

    @Test
    void shouldRejectNullLogger() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new AgentRuntimeSupervisor(

                        EMPTY_WORKER,

                        EMPTY_WORKER,

                        null
                )
        );
    }

    // ========================================================
    // E. Initial lifecycle state — 2 tests
    // ========================================================

    @Test
    void shouldInitiallyBeNotStarted() {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        EMPTY_WORKER,

                        EMPTY_WORKER
                );

        assertAll(

                () -> assertFalse(
                        supervisor.hasStarted()
                ),

                () -> assertFalse(
                        supervisor.isRunning()
                ),

                () -> assertFalse(
                        supervisor.isStopping()
                ),

                () -> assertFalse(
                        supervisor.isReady()
                )
        );
    }

    @Test
    void shouldAllowIdempotentReadinessNotification() {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        EMPTY_WORKER,

                        EMPTY_WORKER
                );

        supervisor.signalReady();

        supervisor.signalReady();

        supervisor.signalReady();

        assertTrue(supervisor.isReady());

        assertFalse(supervisor.hasStarted());
    }

    // ========================================================
    // F. Readiness coordination — 3 tests
    // ========================================================

    @Test
    void shouldBlockCommandWorkerUntilReadiness()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch heartbeatRelease =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch commandRelease =
                new CountDownLatch(1);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            heartbeatRelease.await();
                        },

                        () -> {

                            commandEntered.countDown();

                            commandRelease.await();
                        }
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            assertTrue(supervisor.hasStarted());

            assertTrue(supervisor.isRunning());

            assertFalse(supervisor.isReady());

            assertFalse(

                    commandEntered.await(
                            200,
                            TimeUnit.MILLISECONDS
                    ),

                    "Command worker started before readiness"
            );

            supervisor.signalReady();

            await(commandEntered);

            assertTrue(supervisor.isReady());

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

        } finally {

            heartbeatRelease.countDown();

            commandRelease.countDown();
        }

        assertStopped(supervisor);
    }

    @Test
    void shouldStartCommandWorkerOnlyOnce()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicInteger commandStarts =
                new AtomicInteger();

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        () -> {

                            commandStarts.incrementAndGet();

                            commandEntered.countDown();

                            blocker.await();
                        }
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            supervisor.signalReady();

            supervisor.signalReady();

            await(commandEntered);

            assertEquals(
                    1,
                    commandStarts.get()
            );

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

        } finally {

            blocker.countDown();
        }

        assertEquals(
                1,
                commandStarts.get()
        );
    }

    @Test
    void shouldPreventCommandStartupWhenHeartbeatFailsBeforeReady()
            throws Exception {

        IOException failure =
                new IOException(
                        "Synthetic heartbeat failure"
                );

        AtomicInteger commandStarts =
                new AtomicInteger();

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {
                            throw failure;
                        },

                        () -> {
                            commandStarts.incrementAndGet();
                        }
                );

        IOException observed =
                assertThrowsExactly(

                        IOException.class,

                        supervisor::run
                );

        assertSame(failure, observed);

        assertEquals(
                0,
                commandStarts.get()
        );

        assertFalse(supervisor.isReady());

        assertStopped(supervisor);

        supervisor.signalReady();

        assertFalse(supervisor.isReady());
    }

    // ========================================================
    // G. Independent workers — 2 tests
    // ========================================================

    @Test
    void shouldRunHeartbeatAndCommandOnDifferentThreads()
            throws Exception {

        AtomicReference<Thread> heartbeatThread =
                new AtomicReference<>();

        AtomicReference<Thread> commandThread =
                new AtomicReference<>();

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatThread.set(
                                    Thread.currentThread()
                            );

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        () -> {

                            commandThread.set(
                                    Thread.currentThread()
                            );

                            commandEntered.countDown();

                            blocker.await();
                        }
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            await(commandEntered);

            Thread heartbeat =
                    heartbeatThread.get();

            Thread command =
                    commandThread.get();

            assertAll(

                    () -> assertNotSame(
                            heartbeat,
                            command
                    ),

                    () -> assertEquals(
                            "cloudforge-heartbeat",
                            heartbeat.getName()
                    ),

                    () -> assertEquals(
                            "cloudforge-command",
                            command.getName()
                    ),

                    () -> assertFalse(
                            heartbeat.isDaemon()
                    ),

                    () -> assertFalse(
                            command.isDaemon()
                    )
            );

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertFalse(heartbeat.isAlive());

            assertFalse(command.isAlive());

        } finally {

            blocker.countDown();
        }
    }

    @Test
    void shouldAllowHeartbeatProgressWhileCommandIsBlocked()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch heartbeatProgress =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean commandExited =
                new AtomicBoolean(false);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            await(commandEntered);

                            // Heartbeat work continues after
                            // the command worker has entered
                            // its blocking operation.

                            heartbeatProgress.countDown();

                            blocker.await();
                        },

                        blockingWorker(

                                commandEntered,

                                blocker,

                                commandExited
                        )
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            await(commandEntered);

            await(heartbeatProgress);

            assertFalse(commandExited.get());

            assertTrue(supervisor.isRunning());

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertTrue(commandExited.get());

        } finally {

            blocker.countDown();
        }

        assertStopped(supervisor);
    }

    // ========================================================
    // H. Sibling failure supervision — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldInterruptSiblingWorkerOnFailure(
            boolean heartbeatFails
    ) throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean siblingExited =
                new AtomicBoolean(false);

        IOException failure =
                new IOException(
                        "Synthetic worker failure"
                );

        AgentRuntimeSupervisor.Worker heartbeat;

        AgentRuntimeSupervisor.Worker command;

        if (heartbeatFails) {

            heartbeat = () -> {

                heartbeatEntered.countDown();

                await(commandEntered);

                throw failure;
            };

            command = blockingWorker(

                    commandEntered,

                    blocker,

                    siblingExited
            );

        } else {

            heartbeat = blockingWorker(

                    heartbeatEntered,

                    blocker,

                    siblingExited
            );

            command = () -> {

                commandEntered.countDown();

                throw failure;
            };
        }

        AgentRuntimeSupervisor supervisor =
                createSupervisor(
                        heartbeat,
                        command
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            Throwable observed =
                    runtime.awaitTermination();

            assertSame(failure, observed);

            assertTrue(siblingExited.get());

            assertStopped(supervisor);

        } finally {

            blocker.countDown();
        }
    }

    // ========================================================
    // I. Command exception propagation — 3 tests
    // ========================================================

    private Throwable runWithCommandFailure(
            Exception failure
    ) throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean heartbeatExited =
                new AtomicBoolean(false);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        blockingWorker(

                                heartbeatEntered,

                                blocker,

                                heartbeatExited
                        ),

                        () -> {
                            throw failure;
                        }
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            Throwable observed =
                    runtime.awaitTermination();

            assertTrue(heartbeatExited.get());

            assertStopped(supervisor);

            return observed;

        } finally {

            blocker.countDown();
        }
    }

    @Test
    void shouldPreserveCommandClaimException()
            throws Exception {

        CommandClaimException failure =
                new CommandClaimException(

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertSame(

                failure,

                runWithCommandFailure(failure)
        );
    }

    @Test
    void shouldPreserveCommandResultException()
            throws Exception {

        CommandResultException failure =
                new CommandResultException(

                        CommandResultFailureReason
                                .REQUEST_TIMEOUT
                );

        assertSame(

                failure,

                runWithCommandFailure(failure)
        );
    }

    @Test
    void shouldConvertEligibilityRejectionToRuntimeFailure()
            throws Exception {

        CommandExecutionIneligibilityException failure =
                new CommandExecutionIneligibilityException(

                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                );

        Throwable observed =
                runWithCommandFailure(failure);

        assertEquals(

                IOException.class,

                observed.getClass()
        );

        assertNull(observed.getCause());

        assertTrue(

                observed.getMessage()
                        .contains("worker=COMMAND")
        );
    }

    // ========================================================
    // J. Unexpected termination — 4 tests
    // ========================================================

    @Test
    void shouldRejectUnexpectedHeartbeatReturn()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        EMPTY_WORKER,

                        EMPTY_WORKER
                );

        IOException observed =
                assertThrowsExactly(

                        IOException.class,

                        supervisor::run
                );

        assertTrue(

                observed.getMessage()
                        .contains("worker=HEARTBEAT")
        );

        assertStopped(supervisor);
    }

    @Test
    void shouldRejectUnexpectedCommandReturn()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        EMPTY_WORKER
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            Throwable observed =
                    runtime.awaitTermination();

            assertInstanceOf(

                    IOException.class,

                    observed
            );

            assertTrue(

                    observed.getMessage()
                            .contains("worker=COMMAND")
            );

        } finally {

            blocker.countDown();
        }

        assertStopped(supervisor);
    }

    @Test
    void shouldTreatUnexpectedWorkerInterruptionAsFailure()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            throw new InterruptedException(
                                    "Synthetic worker interruption"
                            );
                        },

                        EMPTY_WORKER
                );

        IOException observed =
                assertThrowsExactly(

                        IOException.class,

                        supervisor::run
                );

        assertTrue(

                observed.getMessage()
                        .contains("worker=HEARTBEAT")
        );

        assertStopped(supervisor);
    }

    @Test
    void shouldPropagateSeriousJvmError()
            throws Exception {

        AssertionError failure =
                new AssertionError(
                        "Synthetic worker error"
                );

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {
                            throw failure;
                        },

                        EMPTY_WORKER
                );

        AssertionError observed =
                assertThrowsExactly(

                        AssertionError.class,

                        supervisor::run
                );

        assertSame(failure, observed);

        assertStopped(supervisor);
    }

    // ========================================================
    // K. Failure sanitization — 2 tests
    // ========================================================

    @Test
    void shouldSanitizeUnexpectedRuntimeException()
            throws Exception {

        String sensitiveMessage =
                "SYNTHETIC_PRIVATE_CREDENTIAL_12345";

        IllegalStateException failure =
                new IllegalStateException(
                        sensitiveMessage
                );

        Throwable observed =
                runWithCommandFailure(failure);

        assertInstanceOf(

                IOException.class,

                observed
        );

        assertNull(observed.getCause());

        assertFalse(

                observed.getMessage()
                        .contains(sensitiveMessage)
        );

        assertFalse(

                combinedLogs()
                        .contains(sensitiveMessage)
        );
    }

    @Test
    void shouldSanitizeUnexpectedCheckedException()
            throws Exception {

        String sensitiveMessage =
                "SYNTHETIC_PRIVATE_PAYLOAD_67890";

        Exception failure =
                new Exception(sensitiveMessage);

        Throwable observed =
                runWithCommandFailure(failure);

        assertInstanceOf(

                IOException.class,

                observed
        );

        assertNull(observed.getCause());

        assertFalse(

                observed.getMessage()
                        .contains(sensitiveMessage)
        );

        assertFalse(

                combinedLogs()
                        .contains(sensitiveMessage)
        );
    }

    // ========================================================
    // L. Cooperative shutdown — 4 tests
    // ========================================================

    @Test
    void shouldStopBeforeReadinessWhenApplicationIsInterrupted()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean heartbeatExited =
                new AtomicBoolean(false);

        AtomicInteger commandStarts =
                new AtomicInteger();

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        blockingWorker(

                                heartbeatEntered,

                                blocker,

                                heartbeatExited
                        ),

                        () -> {
                            commandStarts.incrementAndGet();
                        }
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertTrue(heartbeatExited.get());

            assertEquals(
                    0,
                    commandStarts.get()
            );

            assertFalse(supervisor.isReady());

        } finally {

            blocker.countDown();
        }

        assertStopped(supervisor);
    }

    @Test
    void shouldJoinBothWorkersBeforeReturning()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean heartbeatExited =
                new AtomicBoolean(false);

        AtomicBoolean commandExited =
                new AtomicBoolean(false);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        blockingWorker(

                                heartbeatEntered,

                                blocker,

                                heartbeatExited
                        ),

                        blockingWorker(

                                commandEntered,

                                blocker,

                                commandExited
                        )
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            supervisor.signalReady();

            await(commandEntered);

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertTrue(heartbeatExited.get());

            assertTrue(commandExited.get());

        } finally {

            blocker.countDown();
        }

        assertStopped(supervisor);
    }

    @Test
    void shouldPreserveApplicationInterruptStatus()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        EMPTY_WORKER
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertTrue(

                    runtime.interruptedOnExit.get()
            );

        } finally {

            blocker.countDown();
        }
    }

    @Test
    void shouldRejectPreInterruptedStartup() {

        AtomicInteger workerStarts =
                new AtomicInteger();

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {
                            workerStarts.incrementAndGet();
                        },

                        () -> {
                            workerStarts.incrementAndGet();
                        }
                );

        try {

            Thread.currentThread().interrupt();

            assertThrowsExactly(

                    InterruptedException.class,

                    supervisor::run
            );

            assertFalse(supervisor.hasStarted());

            assertFalse(supervisor.isRunning());

            assertEquals(
                    0,
                    workerStarts.get()
            );

        } finally {

            Thread.interrupted();
        }
    }

    // ========================================================
    // M. Shutdown cleanup coordination — 1 test
    // ========================================================

    @Test
    void shouldWaitForWorkerCleanupBeforeReturning()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch commandEntered =
                new CountDownLatch(1);

        CountDownLatch cleanupEntered =
                new CountDownLatch(1);

        CountDownLatch cleanupRelease =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AtomicBoolean cleanupCompleted =
                new AtomicBoolean(false);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        () -> {

                            commandEntered.countDown();

                            try {

                                blocker.await();

                            } finally {

                                cleanupEntered.countDown();

                                try {

                                    if (!cleanupRelease.await(
                                            WAIT_SECONDS,
                                            TimeUnit.SECONDS
                                    )) {

                                        throw new IllegalStateException(
                                                "Cleanup test timed out"
                                        );
                                    }

                                    cleanupCompleted.set(true);

                                } catch (
                                        InterruptedException exception
                                ) {

                                    Thread.currentThread()
                                            .interrupt();

                                    throw exception;
                                }
                            }
                        }
                );

        RunningRuntime runtime =
                new RunningRuntime(supervisor);

        try {

            await(heartbeatEntered);

            supervisor.signalReady();

            await(commandEntered);

            runtime.interrupt();

            await(cleanupEntered);

            assertTrue(runtime.isAlive());

            assertTrue(supervisor.isStopping());

            assertFalse(cleanupCompleted.get());

            cleanupRelease.countDown();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

            assertTrue(cleanupCompleted.get());

        } finally {

            cleanupRelease.countDown();

            blocker.countDown();

            runtime.close();
        }

        assertStopped(supervisor);
    }

    // ========================================================
    // N. Restart protection — 2 tests
    // ========================================================

    @Test
    void shouldRejectRestartAfterWorkerFailure()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            throw new IOException(
                                    "Synthetic worker failure"
                            );
                        },

                        EMPTY_WORKER
                );

        assertThrowsExactly(

                IOException.class,

                supervisor::run
        );

        assertThrowsExactly(

                IllegalStateException.class,

                supervisor::run
        );

        assertStopped(supervisor);
    }

    @Test
    void shouldRejectConcurrentSupervisorStartup()
            throws Exception {

        CountDownLatch heartbeatEntered =
                new CountDownLatch(1);

        CountDownLatch blocker =
                new CountDownLatch(1);

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        () -> {

                            heartbeatEntered.countDown();

                            blocker.await();
                        },

                        EMPTY_WORKER
                );

        try (
                RunningRuntime runtime =
                        new RunningRuntime(supervisor)
        ) {

            await(heartbeatEntered);

            assertThrowsExactly(

                    IllegalStateException.class,

                    supervisor::run
            );

            assertTrue(supervisor.isRunning());

            runtime.interrupt();

            assertInstanceOf(

                    InterruptedException.class,

                    runtime.awaitTermination()
            );

        } finally {

            blocker.countDown();
        }

        assertStopped(supervisor);
    }

    // ========================================================
    // O. Runtime logging — 1 test
    // ========================================================

    @Test
    void shouldLogRuntimeLifecycle()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor(

                        EMPTY_WORKER,

                        EMPTY_WORKER
                );

        assertThrowsExactly(

                IOException.class,

                supervisor::run
        );

        assertTrue(

                logs.contains(
                        "Agent runtime supervisor started"
                )
        );

        assertTrue(

                logs.contains(
                        "Agent runtime supervisor stopped"
                )
        );

        assertTrue(

                combinedLogs()
                        .contains("worker=HEARTBEAT")
        );
    }
}