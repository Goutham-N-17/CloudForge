package com.cloudforge.agent.runtime;

import com.cloudforge.agent.workload.report.WorkloadReportException;
import com.cloudforge.agent.workload.report.WorkloadReportFailureReason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The optional workload status worker of the Agent runtime.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AgentRuntimeSupervisorStatusWorkerTest {

    private static final AgentRuntimeSupervisor.Worker BLOCKING =
            () -> new CountDownLatch(1).await();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    @Test
    void shouldStartStatusWorkerOnlyAfterReadiness() throws Exception {

        CountDownLatch heartbeatEntered = new CountDownLatch(1);
        CountDownLatch statusEntered = new CountDownLatch(1);
        AtomicReference<String> statusThread = new AtomicReference<>();
        AtomicBoolean statusExited = new AtomicBoolean();

        AgentRuntimeSupervisor supervisor = new AgentRuntimeSupervisor(
                () -> {
                    heartbeatEntered.countDown();
                    new CountDownLatch(1).await();
                },
                BLOCKING,
                () -> {
                    try {
                        statusThread.set(Thread.currentThread().getName());
                        statusEntered.countDown();
                        new CountDownLatch(1).await();
                    } finally {
                        statusExited.set(true);
                    }
                },
                logs::add
        );

        Thread application = start(supervisor);

        assertTrue(heartbeatEntered.await(5, TimeUnit.SECONDS));
        assertFalse(statusEntered.await(200, TimeUnit.MILLISECONDS));

        supervisor.signalReady();

        assertTrue(statusEntered.await(5, TimeUnit.SECONDS));
        assertEquals("cloudforge-workload-status", statusThread.get());

        application.interrupt();
        application.join(10_000);

        assertFalse(application.isAlive());
        assertInstanceOf(
                InterruptedException.class,
                applicationFailure.get()
        );
        assertTrue(statusExited.get());
    }

    @Test
    void shouldStopAgentWhenReportingEndsForGood() throws Exception {

        WorkloadReportException ended = new WorkloadReportException(
                WorkloadReportFailureReason.AUTHENTICATION_FAILED);
        CountDownLatch heartbeatEntered = new CountDownLatch(1);
        AtomicBoolean heartbeatExited = new AtomicBoolean();

        // The status worker fails only after the heartbeat worker
        // is running. Otherwise the supervisor may interrupt the
        // heartbeat thread before its worker body starts, and the
        // test would depend on thread scheduling.

        AgentRuntimeSupervisor supervisor = new AgentRuntimeSupervisor(
                () -> {
                    try {
                        heartbeatEntered.countDown();
                        new CountDownLatch(1).await();
                    } finally {
                        heartbeatExited.set(true);
                    }
                },
                BLOCKING,
                () -> {
                    assertTrue(heartbeatEntered.await(5, TimeUnit.SECONDS));
                    throw ended;
                },
                logs::add
        );

        supervisor.signalReady();

        assertSame(ended, assertThrows(IOException.class, supervisor::run));
        assertTrue(heartbeatExited.get());
        assertFalse(supervisor.isRunning());
    }

    @Test
    void shouldRejectUnexpectedStatusReturn() {

        AgentRuntimeSupervisor supervisor = new AgentRuntimeSupervisor(
                BLOCKING,
                BLOCKING,
                () -> {
                },
                logs::add
        );

        supervisor.signalReady();

        IOException failure = assertThrows(
                IOException.class,
                supervisor::run
        );

        assertTrue(failure.getMessage().contains("worker=WORKLOAD_STATUS"));
    }

    @Test
    void shouldNotStartStatusWorkerWhenHeartbeatFailsBeforeReady() {

        AtomicBoolean statusStarted = new AtomicBoolean();
        IOException heartbeatFailure = new IOException("heartbeat");

        AgentRuntimeSupervisor supervisor = new AgentRuntimeSupervisor(
                () -> {
                    throw heartbeatFailure;
                },
                BLOCKING,
                () -> statusStarted.set(true),
                logs::add
        );

        assertSame(
                heartbeatFailure,
                assertThrows(IOException.class, supervisor::run)
        );
        assertFalse(statusStarted.get());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private final AtomicReference<Throwable> applicationFailure =
            new AtomicReference<>();

    private Thread start(AgentRuntimeSupervisor supervisor) {

        Thread thread = new Thread(() -> {
            try {
                supervisor.run();
            } catch (Throwable exception) {
                applicationFailure.set(exception);
            }
        }, "status-test-application");

        thread.start();

        return thread;
    }
}
