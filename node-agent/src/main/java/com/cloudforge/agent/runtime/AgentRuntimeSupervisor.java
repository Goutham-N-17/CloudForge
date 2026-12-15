package com.cloudforge.agent.runtime;

import java.io.IOException;

import java.util.Objects;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import java.util.function.Consumer;

/**
 * Supervises independent heartbeat and command workers.
 *
 * Command polling cannot begin until the initial
 * node readiness gate has been opened.
 *
 * Termination of either worker causes coordinated
 * interruption and shutdown of both workers.
 *
 * The supervisor does not restart failed workers.
 *
 * Both workers must terminate before control is
 * returned to the application.
 */
public final class AgentRuntimeSupervisor {

    // ========================================================
    // A. Worker execution contract
    // ========================================================

    @FunctionalInterface
    public interface Worker {

        void run() throws Exception;
    }

    // ========================================================
    // B. Worker identification
    // ========================================================

    private enum WorkerType {

        HEARTBEAT,

        COMMAND,

        WORKLOAD_STATUS
    }

    // ========================================================
    // C. Immutable worker termination information
    // ========================================================

    private record WorkerTermination(

            WorkerType worker,

            Throwable failure

    ) {
    }

    // ========================================================
    // D. Dependencies
    // ========================================================

    private final Worker heartbeatWorker;

    private final Worker commandWorker;

    /** Optional, started after the readiness gate like commands. */
    private final Worker statusWorker;

    private final Consumer<String> logger;

    // ========================================================
    // E. Lifecycle state
    // ========================================================

    private final AtomicBoolean started =
            new AtomicBoolean(false);

    private final AtomicBoolean running =
            new AtomicBoolean(false);

    private final AtomicBoolean stopping =
            new AtomicBoolean(false);

    // ========================================================
    // F. Worker coordination
    // ========================================================

    private final CountDownLatch readinessGate =
            new CountDownLatch(1);

    private final CountDownLatch terminationSignal =
            new CountDownLatch(1);

    private final AtomicReference<WorkerTermination>
            firstTermination = new AtomicReference<>();

    // ========================================================
    // G. Constructor
    // ========================================================

    public AgentRuntimeSupervisor(

            Worker heartbeatWorker,

            Worker commandWorker,

            Consumer<String> logger

    ) {

        this(heartbeatWorker, commandWorker, null, logger);
    }

    /**
     * @param statusWorker workload status worker, or null
     */
    public AgentRuntimeSupervisor(

            Worker heartbeatWorker,

            Worker commandWorker,

            Worker statusWorker,

            Consumer<String> logger

    ) {

        this.statusWorker = statusWorker;

        this.heartbeatWorker =
                Objects.requireNonNull(
                        heartbeatWorker,
                        "Heartbeat worker is required"
                );

        this.commandWorker =
                Objects.requireNonNull(
                        commandWorker,
                        "Command worker is required"
                );

        this.logger =
                Objects.requireNonNull(
                        logger,
                        "Runtime logger is required"
                );
    }

    // ========================================================
    // H. Initial readiness notification
    // ========================================================

    /**
     * Opens the initial readiness gate.
     *
     * The application must invoke this method only
     * after receiving a valid READY heartbeat response.
     *
     * Repeated notifications are harmless.
     */
    public void signalReady() {

        if (!stopping.get()) {

            readinessGate.countDown();
        }
    }

    public boolean isReady() {

        return readinessGate.getCount() == 0;
    }

    // ========================================================
    // I. Supervised runtime execution
    // ========================================================

    public void run()
            throws IOException, InterruptedException {

        ensureNotInterrupted();

        if (!started.compareAndSet(false, true)) {

            throw new IllegalStateException(
                    "Agent runtime has already been started"
            );
        }

        Thread heartbeatThread =
                new Thread(

                        () -> executeWorker(
                                WorkerType.HEARTBEAT,
                                heartbeatWorker
                        ),

                        "cloudforge-heartbeat"
                );

        Thread commandThread =
                new Thread(

                        () -> executeWorker(
                                WorkerType.COMMAND,
                                this::runCommandWorker
                        ),

                        "cloudforge-command"
                );

        Thread statusThread = statusWorker == null
                ? null
                : new Thread(
                        () -> executeWorker(
                                WorkerType.WORKLOAD_STATUS,
                                () -> runAfterReadiness(statusWorker)
                        ),
                        "cloudforge-workload-status"
                );

        // Workers must not silently disappear
        // when the application thread terminates.

        heartbeatThread.setDaemon(false);

        commandThread.setDaemon(false);

        boolean interrupted = false;

        running.set(true);

        try {

            logger.accept(
                    "Agent runtime supervisor started"
            );

            heartbeatThread.start();

            commandThread.start();

            if (statusThread != null) {
                statusThread.setDaemon(false);
                statusThread.start();
            }

            // Block until one worker terminates.

            terminationSignal.await();

        } catch (InterruptedException exception) {

            interrupted = true;

        } finally {

            stopping.set(true);

            // Interrupt both workers even if one
            // has already terminated.

            heartbeatThread.interrupt();

            commandThread.interrupt();

            if (statusThread != null) {
                statusThread.interrupt();
            }

            // Always wait for both workers.
            //
            // This prevents the application from
            // releasing its instance lock while
            // background execution is still active.

            interrupted |= joinUninterruptibly(
                    heartbeatThread
            );

            interrupted |= joinUninterruptibly(
                    commandThread
            );

            if (statusThread != null) {
                interrupted |= joinUninterruptibly(statusThread);
            }

            running.set(false);

            if (interrupted) {

                Thread.currentThread().interrupt();
            }

            logger.accept(
                    "Agent runtime supervisor stopped"
            );
        }

        // Preserve genuine worker failures even
        // when shutdown and failure happen together.

        WorkerTermination termination =
                firstTermination.get();

        if (termination != null) {

            propagateTermination(termination);
        }

        if (interrupted) {

            throw new InterruptedException(
                    "Agent runtime interrupted"
            );
        }

        throw new IOException(
                "Agent runtime terminated unexpectedly"
        );
    }

    // ========================================================
    // J. Readiness-gated command execution
    // ========================================================

    private void runCommandWorker()
            throws Exception {

        logger.accept(
                "Command worker waiting for initial readiness"
        );

        readinessGate.await();

        ensureNotInterrupted();

        if (stopping.get()) {

            return;
        }

        logger.accept(
                "Initial readiness confirmed; starting command worker"
        );

        commandWorker.run();
    }

    // ========================================================
    // K. Worker execution wrapper
    // ========================================================

    private void runAfterReadiness(Worker worker)
            throws Exception {

        readinessGate.await();

        ensureNotInterrupted();

        if (!stopping.get()) {

            worker.run();
        }
    }

    private void executeWorker(

            WorkerType workerType,

            Worker worker

    ) {

        Throwable failure = null;

        try {

            ensureNotInterrupted();

            worker.run();

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            failure = exception;

        } catch (Throwable exception) {

            // Capture the failure for propagation
            // to the supervising application thread.
            //
            // Never print arbitrary exception messages
            // or sensitive execution information.

            failure = exception;

        } finally {

            // Cooperative termination caused by the
            // supervisor must not replace the original
            // failure that triggered shutdown.

            if (!stopping.get()) {

                firstTermination.compareAndSet(

                        null,

                        new WorkerTermination(
                                workerType,
                                failure
                        )
                );
            }

            terminationSignal.countDown();
        }
    }

    // ========================================================
    // L. Worker termination propagation
    // ========================================================

    private void propagateTermination(
            WorkerTermination termination
    ) throws IOException {

        Throwable failure =
                termination.failure();

        logger.accept(

                "Agent worker terminated"

                        + "; worker="
                        + termination.worker().name()
        );

        // Preserve existing checked exception types,
        // including HeartbeatException and the command
        // communication exceptions derived from IOException.

        if (failure instanceof IOException exception) {

            throw exception;
        }

        // Serious JVM failures must not be silently
        // converted into ordinary communication failures.

        if (failure instanceof Error error) {

            throw error;
        }

        // Unexpected termination, self-interruption
        // or internal runtime exceptions are terminal.
        //
        // Do not attach an arbitrary failure as a cause.

        throw new IOException(

                "Agent worker terminated unexpectedly"

                        + "; worker="
                        + termination.worker().name()
        );
    }

    // ========================================================
    // M. Interruption-safe worker joining
    // ========================================================

    private static boolean joinUninterruptibly(
            Thread worker
    ) {

        boolean interrupted = false;

        while (worker.isAlive()) {

            try {

                worker.join();

            } catch (InterruptedException exception) {

                interrupted = true;
            }
        }

        return interrupted;
    }

    // ========================================================
    // N. Runtime state inspection
    // ========================================================

    public boolean hasStarted() {

        return started.get();
    }

    public boolean isRunning() {

        return running.get();
    }

    public boolean isStopping() {

        return stopping.get();
    }

    // ========================================================
    // O. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Agent runtime interrupted"
            );
        }
    }
}