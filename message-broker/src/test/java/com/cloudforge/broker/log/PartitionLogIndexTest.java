package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class PartitionLogIndexTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T11:00:00Z"), ZoneOffset.UTC);
    private static final long ALL = Long.MAX_VALUE;
    private static final int INTERVAL = OffsetIndex.INTERVAL_BYTES;

    @TempDir
    Path temporary;

    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<PartitionLog> opened = new ArrayList<>();

    @AfterEach
    void closeLogs() {
        opened.forEach(PartitionLog::close);
    }

    // ========================================================
    // Helpers
    // ========================================================

    /** A channel of a real file that counts reads and can hold the force of an append. */
    static final class CountingChannel implements LogChannel {

        private final LogChannel delegate;
        final AtomicInteger reads = new AtomicInteger();
        volatile CountDownLatch forceEntered;
        volatile CountDownLatch forceReleased;
        volatile boolean failForce;

        CountingChannel(Path file) throws IOException {
            this.delegate = LogChannel.open(file);
        }

        @Override
        public int write(ByteBuffer source, long position) throws IOException {
            return delegate.write(source, position);
        }

        @Override
        public int read(ByteBuffer target, long position) throws IOException {
            reads.incrementAndGet();
            return delegate.read(target, position);
        }

        @Override
        public void force() throws IOException {
            CountDownLatch entered = forceEntered;
            if (entered != null) {
                entered.countDown();
                try {
                    forceReleased.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
            }
            if (failForce) {
                throw new IOException("injected");
            }
            delegate.force();
        }

        @Override
        public long size() throws IOException {
            return delegate.size();
        }

        @Override
        public void truncate(long size) throws IOException {
            delegate.truncate(size);
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

    private Path file() throws IOException {
        Path file = temporary.resolve(PartitionLog.FILE_NAME);
        if (!Files.exists(file)) {
            Files.createFile(file);
        }
        return file;
    }

    private PartitionLog open() throws IOException {
        PartitionLog log = PartitionLog.open(file(), "invoices/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK,
                logs::add);
        opened.add(log);
        return log;
    }

    private PartitionLog open(LogChannel channel) throws IOException {
        PartitionLog log = PartitionLog.open(channel, "invoices/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK,
                () -> Long.MAX_VALUE, logs::add);
        opened.add(log);
        return log;
    }

    private void reopen(PartitionLog log) {
        log.close();
        opened.remove(log);
    }

    /** A record whose value names its number and has a size between 1 and 2000 bytes. */
    private static RecordInput numbered(int number, Random random) {
        byte[] value = new byte[1 + random.nextInt(2000)];
        byte[] name = ("r" + number + ":").getBytes(StandardCharsets.UTF_8);
        random.nextBytes(value);
        System.arraycopy(name, 0, value, 0, Math.min(name.length, value.length));
        Optional<byte[]> key = number % 3 == 0 ? Optional.of(new byte[]{(byte) number}) : Optional.empty();
        Optional<String> eventId = number % 5 == 0 ? Optional.of("event-" + number) : Optional.empty();
        return new RecordInput(eventId, key, value);
    }

    private static void appendNumbered(PartitionLog log, int count, long seed) throws LogException {
        Random random = new Random(seed);
        int number = 0;
        while (number < count) {
            int batch = Math.min(count - number, 1 + random.nextInt(5));
            List<RecordInput> records = new ArrayList<>();
            for (int i = 0; i < batch; i++) {
                records.add(numbered(number++, random));
            }
            log.append(records);
        }
    }

    /** Every offset fetched alone and in batches through the index matches the sequential scan. */
    private static void assertIndexedFetchMatchesScan(PartitionLog log) throws Exception {

        List<Record> truth = log.readCommitted();
        assertEquals(log.end().nextOffset(), truth.size());

        for (int offset = 0; offset < truth.size(); offset++) {
            PartitionLog.Fetched one = log.read(offset, 1, ALL);
            assertEquals(1, one.records().size());
            assertSame(truth.get(offset), one.records().get(0));
            assertEquals(offset + 1, one.nextOffset());
        }

        for (int offset = 0; offset < truth.size(); offset += 37) {
            PartitionLog.Fetched batch = log.read(offset, 50, ALL);
            int expected = Math.min(50, truth.size() - offset);
            assertEquals(expected, batch.records().size());
            for (int i = 0; i < expected; i++) {
                assertSame(truth.get(offset + i), batch.records().get(i));
            }
        }

        assertEquals(List.of(), log.read(truth.size(), 10, ALL).records());
        assertEquals(LogException.Reason.OFFSET_OUT_OF_RANGE,
                assertThrows(LogException.class, () -> log.read(truth.size() + 1L, 10, ALL)).reason());
    }

    private static void assertSame(Record expected, Record actual) {
        assertEquals(expected.offset(), actual.offset());
        assertEquals(expected.timestamp(), actual.timestamp());
        assertEquals(expected.eventId(), actual.eventId());
        assertEquals(expected.key().isPresent(), actual.key().isPresent());
        expected.key().ifPresent(key -> assertArrayEquals(key, actual.key().orElseThrow()));
        assertArrayEquals(expected.value(), actual.value());
    }

    /** Index entries as {offset, position} pairs, found by querying every offset. */
    private static List<String> entries(PartitionLog log) {
        List<String> entries = new ArrayList<>();
        String last = null;
        for (long offset = 0; offset < log.end().nextOffset(); offset++) {
            long[] entry = log.index().floor(offset);
            String text = entry[0] + "@" + entry[1];
            if (!text.equals(last)) {
                entries.add(text);
                last = text;
            }
        }
        return entries;
    }

    /** Each index entry points to the start of the frame of its offset. */
    private static void assertEntriesPointToFrames(PartitionLog log) throws Exception {
        List<Record> truth = log.readCommitted();
        long position = 0;
        List<Long> starts = new ArrayList<>();
        for (Record record : truth) {
            starts.add(position);
            position += RecordFrame.OVERHEAD + record.eventId().map(String::length).orElse(0)
                    + record.key().map(k -> k.length).orElse(0) + record.value().length;
        }
        assertEquals(log.end().position(), position);

        for (String entry : entries(log)) {
            long offset = Long.parseLong(entry.substring(0, entry.indexOf('@')));
            long at = Long.parseLong(entry.substring(entry.indexOf('@') + 1));
            assertEquals(starts.get((int) offset), at, "entry " + entry);
            assertTrue(at < log.end().position(), "No entry points past the committed end");
        }
    }

    // ========================================================
    // Indexed fetch against the sequential truth
    // ========================================================

    @Test
    void shouldFetchEveryOffsetThroughTheIndexAsTheScanReadsIt() throws Exception {

        PartitionLog log = open();
        appendNumbered(log, 3_000, 17);

        assertTrue(log.end().position() > 40L * INTERVAL, "The log spans many intervals: " + log.end().position());
        assertTrue(log.index().size() > 40);
        assertIndexedFetchMatchesScan(log);
        assertEntriesPointToFrames(log);
    }

    @Test
    void shouldRebuildTheSameIndexAfterARestart() throws Exception {

        PartitionLog first = open();
        appendNumbered(first, 2_000, 23);
        List<String> before = entries(first);
        int sizeBefore = first.index().size();
        reopen(first);

        PartitionLog second = open();

        assertEquals(sizeBefore, second.index().size());
        assertEquals(before, entries(second));
        assertIndexedFetchMatchesScan(second);

        appendNumbered(second, 500, 29);
        assertIndexedFetchMatchesScan(second);
        assertEntriesPointToFrames(second);
    }

    @Test
    void shouldMatchTheScanAfterConcurrentAppendsAndARestart() throws Exception {

        PartitionLog log = open();
        ExecutorService executor = Executors.newFixedThreadPool(4);
        List<Future<?>> writers = new ArrayList<>();

        try {
            for (int w = 0; w < 4; w++) {
                long seed = 100 + w;
                writers.add(executor.submit(() -> {
                    appendNumbered(log, 600, seed);
                    return null;
                }));
            }
            // Fetches run while the writers append.
            while (writers.stream().anyMatch(f -> !f.isDone())) {
                long end = log.end().nextOffset();
                if (end > 0) {
                    PartitionLog.Fetched fetched = log.read(end - 1, 5, ALL);
                    assertEquals(end - 1, fetched.records().get(0).offset());
                }
            }
            for (Future<?> writer : writers) {
                writer.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(2_400, log.end().nextOffset());
        assertIndexedFetchMatchesScan(log);
        assertEntriesPointToFrames(log);
        List<String> before = entries(log);
        reopen(log);

        PartitionLog restarted = open();

        assertEquals(before, entries(restarted));
        assertIndexedFetchMatchesScan(restarted);
    }

    // ========================================================
    // Index consistency with the committed log
    // ========================================================

    @Test
    void shouldIndexAnAppendOnlyOnceItIsCommitted() throws Exception {

        CountingChannel channel = new CountingChannel(file());
        PartitionLog log = open(channel);
        log.append(List.of(RecordInput.of(new byte[100])));
        assertEquals(1, log.index().size());

        channel.forceReleased = new CountDownLatch(1);
        channel.forceEntered = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            // Two frames of 70000 bytes: the second starts beyond the first interval boundary.
            Future<PartitionLog.Appended> append = executor.submit(() -> log.append(List.of(
                    RecordInput.of(new byte[70_000]), RecordInput.of(new byte[70_000]))));
            assertTrue(channel.forceEntered.await(10, TimeUnit.SECONDS));

            assertEquals(1, log.index().size(), "Written but not committed frames are not indexed");
            assertArrayEquals(new long[]{0, 0}, log.index().floor(2));

            channel.forceEntered = null;
            channel.forceReleased.countDown();
            append.get(10, TimeUnit.SECONDS);
        } finally {
            channel.forceReleased.countDown();
            executor.shutdownNow();
        }

        assertEquals(2, log.index().size());
        assertArrayEquals(new long[]{2, RecordFrame.OVERHEAD + 100L + RecordFrame.OVERHEAD + 70_000L},
                log.index().floor(2));
        assertIndexedFetchMatchesScan(log);
    }

    @Test
    void shouldNotIndexAFailedAppend() throws Exception {

        CountingChannel channel = new CountingChannel(file());
        PartitionLog log = open(channel);
        log.append(List.of(RecordInput.of(new byte[100])));

        channel.failForce = true;

        assertThrows(LogException.class, () -> log.append(List.of(RecordInput.of(new byte[70_000]),
                RecordInput.of(new byte[10]))));
        assertEquals(PartitionLog.State.FENCED, log.state());
        assertEquals(1, log.index().size());
        assertEquals(1, log.end().nextOffset());
    }

    @Test
    void shouldIndexOnlyTheFramesBeforeAnIncompleteTail() throws Exception {

        PartitionLog first = open();
        appendNumbered(first, 300, 31);
        long committed = first.end().position();
        long records = first.end().nextOffset();
        reopen(first);

        // A frame of 70000 bytes whose write stopped after 20000 bytes.
        ByteBuffer frame = ByteBuffer.allocate(RecordFrame.size(RecordInput.of(new byte[70_000])));
        RecordFrame.encode(frame, records, CLOCK.millis(), RecordInput.of(new byte[70_000]));
        Files.write(file(), java.util.Arrays.copyOf(frame.array(), 20_000), StandardOpenOption.APPEND);

        PartitionLog second = open();

        assertEquals(committed, second.end().position());
        assertEquals(records, second.end().nextOffset());
        assertEntriesPointToFrames(second);
        assertIndexedFetchMatchesScan(second);

        second.append(List.of(RecordInput.of(new byte[70_000]), RecordInput.of(new byte[5])));
        assertIndexedFetchMatchesScan(second);
        assertEntriesPointToFrames(second);
    }

    @Test
    void shouldIndexOnlyTheFramesBeforeDamage() throws Exception {

        PartitionLog first = open();
        appendNumbered(first, 400, 37);
        List<Record> truth = first.readCommitted();
        reopen(first);

        // The checksum of the record at offset 300 changes.
        long position = 0;
        for (int i = 0; i < 300; i++) {
            Record record = truth.get(i);
            position += RecordFrame.OVERHEAD + record.eventId().map(String::length).orElse(0)
                    + record.key().map(k -> k.length).orElse(0) + record.value().length;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file().toFile(), "rw")) {
            raf.seek(position + RecordFrame.LENGTH_BYTES);
            raf.write(raf.read() ^ 0xff);
        }

        PartitionLog second = open();

        assertEquals(PartitionLog.State.QUARANTINED, second.state());
        assertEquals(300, second.end().nextOffset());
        for (String entry : entries(second)) {
            long at = Long.parseLong(entry.substring(entry.indexOf('@') + 1));
            assertTrue(at < position, "entry " + entry + " before the damage at " + position);
        }
        assertTrue(second.index().floor(Long.MAX_VALUE)[0] < 300);
    }

    // ========================================================
    // Seek cost and bounds
    // ========================================================

    @Test
    void shouldFollowAtMostOneIntervalOfFramesToReachAnOffset() throws Exception {

        CountingChannel channel = new CountingChannel(file());
        PartitionLog log = open(channel);
        for (int i = 0; i < 300; i++) {
            List<RecordInput> batch = new ArrayList<>();
            for (int j = 0; j < 100; j++) {
                batch.add(RecordInput.of(new byte[100]));
            }
            log.append(batch);
        }

        // 30000 frames of 136 bytes: a walk from the start would read up to 30000 lengths.
        int framesPerInterval = INTERVAL / (RecordFrame.OVERHEAD + 100) + 1;

        for (long offset : new long[]{0, 1, 481, 482, 15_000, 29_998, 29_999}) {
            channel.reads.set(0);
            PartitionLog.Fetched fetched = log.read(offset, 1, ALL);
            assertEquals(offset, fetched.records().get(0).offset());
            assertTrue(channel.reads.get() <= framesPerInterval + 2,
                    "offset " + offset + " needed " + channel.reads.get() + " reads");
        }

        channel.reads.set(0);
        assertEquals(List.of(), log.read(30_000, 1, ALL).records());
        assertEquals(0, channel.reads.get(), "A fetch at the end reads nothing");
    }

    @Test
    void shouldKeepTheIndexWithinItsBound() throws Exception {

        PartitionLog log = open();
        appendNumbered(log, 3_000, 41);

        assertTrue(log.index().size() <= OffsetIndex.maxEntries(log.end().position()));
        assertTrue(log.index().size() >= log.end().position() / INTERVAL / 2,
                "An entry about every interval: " + log.index().size());
        assertTrue(log.index().memoryBytes() <= 16L * OffsetIndex.maxEntries(BrokerLimits.DEFAULTS.maxPartitionBytes()));
    }

    @Test
    void shouldHandleAnEmptyLog() throws Exception {

        PartitionLog log = open();

        assertEquals(0, log.index().size());
        assertEquals(List.of(), log.read(0, 10, ALL).records());
        assertFalse(logs.stream().anyMatch(line -> line.contains("quarantined")));
    }
}
