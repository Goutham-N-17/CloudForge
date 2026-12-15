package com.cloudforge.controlplane.node.entity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeWorkloadReportTest {

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final Instant RECEIVED_AT =
            CREATED_AT.plusSeconds(15);

    private Node node;

    @BeforeEach
    void setUp() {
        node = new Node(
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                CREATED_AT
        );
    }

    @Test
    void shouldStartWithoutAcceptedReport() {
        assertEquals(0L, node.getLastReportSequence());
    }

    /**
     * Heartbeats use the sequences in between, so gaps are normal.
     */
    @Test
    void shouldAcceptIncreasingSequencesWithGaps() {

        node.acceptWorkloadReport(3L, RECEIVED_AT);
        node.acceptWorkloadReport(9L, RECEIVED_AT.plusSeconds(15));

        assertEquals(9L, node.getLastReportSequence());
        assertEquals(RECEIVED_AT.plusSeconds(15), node.getUpdatedAt());
    }

    @Test
    void shouldRejectRepeatedAndOlderSequences() {

        node.acceptWorkloadReport(5L, RECEIVED_AT);

        assertThrows(
                IllegalArgumentException.class,
                () -> node.acceptWorkloadReport(5L, RECEIVED_AT)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> node.acceptWorkloadReport(4L, RECEIVED_AT)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> node.acceptWorkloadReport(0L, RECEIVED_AT)
        );
        assertEquals(5L, node.getLastReportSequence());
    }

    @Test
    void shouldRequireReceiveTime() {

        assertThrows(
                NullPointerException.class,
                () -> node.acceptWorkloadReport(1L, null)
        );
        assertEquals(0L, node.getLastReportSequence());
    }

    // ========================================================
    // Reconciliation
    // ========================================================

    @Test
    void shouldCompleteReconciliationOnce() {

        assertTrue(node.isReconciliationRequired());

        assertTrue(node.completeReconciliation(RECEIVED_AT));
        assertFalse(node.isReconciliationRequired());
        assertEquals(RECEIVED_AT, node.getUpdatedAt());

        assertFalse(node.completeReconciliation(
                RECEIVED_AT.plusSeconds(15)));
        assertEquals(RECEIVED_AT, node.getUpdatedAt());
    }

    @Test
    void shouldRequireCompletionTime() {

        assertThrows(
                NullPointerException.class,
                () -> node.completeReconciliation(null)
        );
        assertTrue(node.isReconciliationRequired());
    }
}
