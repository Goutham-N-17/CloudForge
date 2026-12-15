package com.cloudforge.agent.workload.report;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportTriggerTest {

    private final ReportTrigger trigger = new ReportTrigger();

    @Test
    void shouldEndWaitWhenReportIsRequested() {

        trigger.request();

        assertTimeoutPreemptively(
                Duration.ofSeconds(5),
                () -> trigger.await(Duration.ofMinutes(10))
        );
    }

    /**
     * Requests made during one report lead to one more report.
     */
    @Test
    void shouldCombineRepeatedRequests() throws InterruptedException {

        trigger.request();
        trigger.request();
        trigger.request();

        trigger.await(Duration.ofMinutes(10));

        long started = System.nanoTime();
        trigger.await(Duration.ofMillis(200));

        assertTrue(System.nanoTime() - started
                >= Duration.ofMillis(150).toNanos());
    }

    @Test
    void shouldEndWaitAtTimeLimitWithoutRequest()
            throws InterruptedException {

        long started = System.nanoTime();

        trigger.await(Duration.ofMillis(200));

        assertTrue(System.nanoTime() - started
                >= Duration.ofMillis(150).toNanos());
    }

    @Test
    void shouldEndWaitForRequestFromOtherThread() throws Exception {

        Thread requester = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            trigger.request();
        });

        assertTimeoutPreemptively(
                Duration.ofSeconds(5),
                () -> trigger.await(Duration.ofMinutes(10))
        );

        requester.join();
    }
}
