package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class OffsetIndexTest {

    private static final int INTERVAL = OffsetIndex.INTERVAL_BYTES;

    @Test
    void shouldStartEmptyAndPointToTheStartOfTheLog() {

        OffsetIndex index = new OffsetIndex(BrokerLimits.GIB);

        assertEquals(0, index.size());
        assertArrayEquals(new long[]{0, 0}, index.floor(0));
        assertArrayEquals(new long[]{0, 0}, index.floor(Long.MAX_VALUE));
    }

    @Test
    void shouldIndexTheFirstFrameAtOrAfterEveryInterval() {

        OffsetIndex index = new OffsetIndex(BrokerLimits.GIB);
        long[] positions = {0, 40_000, 70_000, 100_000, 131_072, 140_000, 300_000};

        for (int offset = 0; offset < positions.length; offset++) {
            index.committed(offset, positions[offset]);
        }

        // Entries: offset 0 at 0, offset 2 at 70000, offset 4 at 131072 and offset 6 at 300000.
        assertEquals(4, index.size());
        assertArrayEquals(new long[]{0, 0}, index.floor(1));
        assertArrayEquals(new long[]{2, 70_000}, index.floor(2));
        assertArrayEquals(new long[]{2, 70_000}, index.floor(3));
        assertArrayEquals(new long[]{4, 131_072}, index.floor(5));
        assertArrayEquals(new long[]{6, 300_000}, index.floor(6));
        assertArrayEquals(new long[]{6, 300_000}, index.floor(1_000));
    }

    @Test
    void shouldRefuseAnEntryThatDoesNotFollowTheLastOne() {

        OffsetIndex index = new OffsetIndex(BrokerLimits.GIB);
        index.committed(5, INTERVAL);

        assertThrows(IllegalArgumentException.class, () -> index.committed(5, 2L * INTERVAL));
        assertThrows(IllegalArgumentException.class, () -> index.committed(4, 3L * INTERVAL));
        assertEquals(1, index.size());
        assertThrows(IllegalArgumentException.class, () -> new OffsetIndex(-1));
    }

    @Test
    void shouldGrowOnlyUpToTheEntriesOfTheLogSize() {

        long logBytes = 100L * INTERVAL;
        OffsetIndex index = new OffsetIndex(logBytes);

        for (int i = 0; i <= 100; i++) {
            index.committed(i, (long) i * INTERVAL);
        }

        assertEquals(101, index.size());
        assertEquals(101, OffsetIndex.maxEntries(logBytes));
        assertTrue(index.memoryBytes() <= 16L * OffsetIndex.maxEntries(logBytes), "memory " + index.memoryBytes());
        assertArrayEquals(new long[]{57, 57L * INTERVAL}, index.floor(57));
    }

    @Test
    void shouldBoundTheIndexOfTheLargestPartition() {
        // 1 GiB at most per partition by default: 16385 entries, 256 KiB of entries.
        assertEquals(16_385, OffsetIndex.maxEntries(BrokerLimits.GIB));
        assertEquals(1, OffsetIndex.maxEntries(0));
    }

    @Test
    void shouldGiveReadersOnlyCompleteEntriesWhileTheWriterAdds() throws Exception {

        OffsetIndex index = new OffsetIndex(BrokerLimits.TIB);
        int entries = 200_000;
        long spacing = INTERVAL + 7;
        AtomicLong lastAdded = new AtomicLong(-1);
        AtomicBoolean writing = new AtomicBoolean(true);
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(3);

        try {
            List<Future<?>> readers = List.of(executor.submit(() -> read(index, spacing, lastAdded, writing, failures)),
                    executor.submit(() -> read(index, spacing, lastAdded, writing, failures)));

            for (long offset = 0; offset < entries; offset++) {
                index.committed(offset * 3, offset * spacing);
                lastAdded.set(offset * 3);
            }

            writing.set(false);
            for (Future<?> reader : readers) {
                reader.get(30, TimeUnit.SECONDS);
            }
        } finally {
            writing.set(false);
            executor.shutdownNow();
        }

        assertEquals(List.of(), failures);
        assertEquals(entries, index.size());
    }

    private static void read(OffsetIndex index, long spacing, AtomicLong lastAdded, AtomicBoolean writing,
                             List<Throwable> failures) {
        try {
            while (writing.get()) {
                long known = lastAdded.get();
                if (known < 0) {
                    continue;
                }
                long query = ThreadLocalRandom.current().nextLong(known + 1);
                long[] entry = index.floor(query);
                // Entry offsets are multiples of 3 at positions offset / 3 * spacing.
                assertTrue(entry[0] <= query && query - entry[0] < 3, "floor of " + query + " was " + entry[0]);
                assertEquals(entry[0] / 3 * spacing, entry[1]);
            }
        } catch (Throwable failure) {
            failures.add(failure);
        }
    }
}
