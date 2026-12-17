package com.cloudforge.broker.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BrokerLimitsTest {

    @Test
    void shouldUseTheApprovedDefaults() {

        BrokerLimits limits = BrokerLimits.DEFAULTS;

        assertEquals(1_048_576, limits.maxValueBytes());
        assertEquals(256, limits.maxKeyBytes());
        assertEquals(100, limits.maxBatchRecords());
        assertEquals(4_194_304, limits.maxBatchBytes());
        assertEquals(32, limits.maxPartitionsPerTopic());
        assertEquals(100, limits.maxTopics());
        assertEquals(256, limits.maxTotalPartitions());
        assertEquals(1_073_741_824L, limits.maxPartitionBytes());
        assertEquals(536_870_912L, limits.minFreeDiskBytes());
        assertEquals(64, limits.maxConcurrentRequests());
        assertEquals(1_000, limits.maxFetchRecords());
        assertEquals(8_388_608, limits.maxFetchBytes());
        assertEquals(128, BrokerLimits.MAX_EVENT_ID_LENGTH);
    }

    @Test
    void shouldCountTheFrameOfEveryRecordOfABatch() {

        assertEquals(4_194_304L + 100L * 36, BrokerLimits.DEFAULTS.maxBatchFrameBytes());
    }

    @Test
    void shouldAcceptTheSmallestConsistentLimits() {

        assertDoesNotThrow(() -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
    }

    @Test
    void shouldAcceptABatchThatHoldsExactlyOneLargestRecord() {

        assertDoesNotThrow(() -> new BrokerLimits(
                1024 - 16 - 128, 16, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class, () -> new BrokerLimits(
                1024 - 16 - 127, 16, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
    }

    @Test
    void shouldAcceptAPartitionThatHoldsExactlyOneLargestBatch() {

        int batchBytes = (int) BrokerLimits.MIB - 10 * BrokerLimits.FRAME_OVERHEAD_BYTES;

        assertDoesNotThrow(() -> new BrokerLimits(
                1024, 16, 10, batchBytes, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class, () -> new BrokerLimits(
                1024, 16, 10, batchBytes + 1, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
    }

    @Test
    void shouldRejectEveryLimitOutsideItsBounds() {

        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(0, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 0, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 0, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1023, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 0, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 0, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 0, BrokerLimits.MIB, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB - 1, 0, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, -1, 1, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 0, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 0, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1023));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 1, 1, 1, BrokerLimits.MIB, 0, 1025, 1, 1024));
        assertThrows(IllegalArgumentException.class,
                () -> new BrokerLimits(1, 1, 1, 1024, 2, 1, 1, BrokerLimits.MIB, 0, 1, 1, 1024));
    }
}
