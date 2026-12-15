package com.cloudforge.agent.workload.report;

import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Wakes the status reporter before its next regular report.
 *
 * Several requests during one wait cause one report.
 */
public final class ReportTrigger {

    private final BlockingQueue<Boolean> pending =
            new ArrayBlockingQueue<>(1);

    public void request() {
        pending.offer(Boolean.TRUE);
    }

    /**
     * Waits until a report is requested or the time is over.
     */
    public void await(Duration maximum) throws InterruptedException {
        pending.poll(maximum.toNanos(), TimeUnit.NANOSECONDS);
    }
}
