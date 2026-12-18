package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class PartitionLogReadTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC);
    private static final long ALL = Long.MAX_VALUE;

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

    /** A channel of a real file whose reads can fail and whose force can be held. */
    static final class ControlledChannel implements LogChannel {

        private final LogChannel delegate;

        volatile boolean failReads;
        volatile CountDownLatch forceEntered;
        volatile CountDownLatch forceReleased;

        ControlledChannel(Path file) throws IOException {
            this.delegate = LogChannel.open(file);
        }

        @Override
        public int write(ByteBuffer source, long position) throws IOException {
            return delegate.write(source, position);
        }

        @Override
        public int read(ByteBuffer target, long position) throws IOException {
            if (failReads) {
                throw new IOException("injected");
            }
            return delegate.read(target, position);
        }

        @Override
        public void force() throws IOException {
            CountDownLatch entered = forceEntered;
            CountDownLatch released = forceReleased;
            if (entered != null) {
                entered.countDown();
                try {
                    released.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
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

    private static RecordInput value(String text) {
        return RecordInput.of(text.getBytes(StandardCharsets.UTF_8));
    }

    private static RecordInput sized(int valueBytes) {
        return RecordInput.of(new byte[valueBytes]);
    }

    /** Appends single records with the values v0, v1, ... and returns the log. */
    private static PartitionLog appendValues(PartitionLog log, int count) throws LogException {
        for (int i = 0; i < count; i++) {
            log.append(List.of(value("v" + i)));
        }
        return log;
    }

    private static List<String> values(PartitionLog.Fetched fetched) {
        return fetched.records().stream().map(r -> new String(r.value(), StandardCharsets.UTF_8)).toList();
    }

    private static List<Long> offsets(PartitionLog.Fetched fetched) {
        return fetched.records().stream().map(Record::offset).toList();
    }

    private static LogException.Reason refused(PartitionLog log, long offset) {
        return assertThrows(LogException.class, () -> log.read(offset, 1000, ALL)).reason();
    }

    /** The file position of the frame of an offset, from the frame sizes of single-value records. */
    private static long positionOf(List<RecordInput> records, int offset) {
        long position = 0;
        for (int i = 0; i < offset; i++) {
            position += RecordFrame.size(records.get(i));
        }
        return position;
    }

    private void overwrite(long position, byte[] bytes) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(file().toFile(), "rw")) {
            file.seek(position);
            file.write(bytes);
        }
    }

    // ========================================================
    // Read semantics
    // ========================================================

    @Test
    void shouldReadNothingFromAnEmptyLogAndRefuseBeyondItsEnd() throws Exception {

        PartitionLog log = open();

        PartitionLog.Fetched fetched = log.read(0, 1000, ALL);

        assertEquals(List.of(), fetched.records());
        assertEquals(0, fetched.nextOffset());
        assertEquals(0, fetched.logEndOffset());
        assertEquals(LogException.Reason.OFFSET_OUT_OF_RANGE, refused(log, 1));
    }

    @Test
    void shouldReadFromTheFirstOffsetInOrder() throws Exception {

        PartitionLog log = appendValues(open(), 10);

        PartitionLog.Fetched fetched = log.read(0, 1000, ALL);

        assertEquals(List.of(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L), offsets(fetched));
        assertEquals("v0", values(fetched).get(0));
        assertEquals("v9", values(fetched).get(9));
        assertEquals(10, fetched.nextOffset());
        assertEquals(10, fetched.logEndOffset());
        assertEquals(CLOCK.millis(), fetched.records().get(3).timestamp());
    }

    @Test
    void shouldReadFromAMiddleOffset() throws Exception {

        PartitionLog log = appendValues(open(), 10);

        PartitionLog.Fetched fetched = log.read(4, 1000, ALL);

        assertEquals(List.of(4L, 5L, 6L, 7L, 8L, 9L), offsets(fetched));
        assertEquals(List.of("v4", "v5", "v6", "v7", "v8", "v9"), values(fetched));
        assertEquals(10, fetched.nextOffset());
    }

    @Test
    void shouldReadNothingAtTheEndOfTheLog() throws Exception {

        PartitionLog log = appendValues(open(), 10);

        PartitionLog.Fetched fetched = log.read(10, 1000, ALL);

        assertEquals(List.of(), fetched.records());
        assertEquals(10, fetched.nextOffset());
        assertEquals(10, fetched.logEndOffset());
    }

    @ParameterizedTest
    @ValueSource(longs = {11, 12, 1_000_000, Long.MAX_VALUE})
    void shouldRefuseOffsetsBeyondTheEnd(long offset) throws Exception {
        assertEquals(LogException.Reason.OFFSET_OUT_OF_RANGE, refused(appendValues(open(), 10), offset));
    }

    @Test
    void shouldRefuseInvalidBounds() throws Exception {

        PartitionLog log = appendValues(open(), 2);

        assertThrows(IllegalArgumentException.class, () -> log.read(-1, 10, ALL));
        assertThrows(IllegalArgumentException.class, () -> log.read(0, 0, ALL));
        assertThrows(IllegalArgumentException.class, () -> log.read(0, 10, 0));
    }

    @Test
    void shouldKeepEveryFieldAndBinaryBytes() throws Exception {

        byte[] bytes = new byte[256];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) i;
        }

        PartitionLog log = open();
        log.append(List.of(new RecordInput(Optional.of("order-17"), Optional.of(new byte[]{0, -1}), bytes),
                RecordInput.of(new byte[0])));

        PartitionLog.Fetched fetched = log.read(0, 10, ALL);

        assertEquals(Optional.of("order-17"), fetched.records().get(0).eventId());
        assertArrayEquals(new byte[]{0, -1}, fetched.records().get(0).key().orElseThrow());
        assertArrayEquals(bytes, fetched.records().get(0).value());
        assertEquals(Optional.empty(), fetched.records().get(1).eventId());
        assertEquals(Optional.empty(), fetched.records().get(1).key());
        assertArrayEquals(new byte[0], fetched.records().get(1).value());
    }

    @Test
    void shouldReadTheSameRecordsAfterARestart() throws Exception {

        PartitionLog first = appendValues(open(), 25);
        List<String> before = values(first.read(0, 1000, ALL));
        first.close();

        PartitionLog second = open();

        assertEquals(before, values(second.read(0, 1000, ALL)));
        assertEquals(List.of("v24"), values(second.read(24, 1000, ALL)));
    }

    // ========================================================
    // Bounded reads
    // ========================================================

    @Test
    void shouldStopAtTheRecordBound() throws Exception {

        PartitionLog log = appendValues(open(), 10);

        PartitionLog.Fetched fetched = log.read(2, 3, ALL);

        assertEquals(List.of(2L, 3L, 4L), offsets(fetched));
        assertEquals(5, fetched.nextOffset());
        assertEquals(10, fetched.logEndOffset());
    }

    @Test
    void shouldStopBeforeTheRecordThatExceedsTheByteBound() throws Exception {

        PartitionLog log = open();
        for (int i = 0; i < 5; i++) {
            log.append(List.of(sized(100)));
        }

        assertEquals(2, log.read(0, 1000, 299).records().size());
        assertEquals(3, log.read(0, 1000, 300).records().size(), "A batch exactly at the bound is returned");
        assertEquals(3, log.read(0, 1000, 301).records().size());
        assertEquals(4, log.read(1, 1000, 300).nextOffset());
    }

    @Test
    void shouldCountEventIdKeyAndValueBytes() throws Exception {

        PartitionLog log = open();
        for (int i = 0; i < 5; i++) {
            // 10 + 20 + 70 = 100 bytes of record data.
            log.append(List.of(new RecordInput(Optional.of("event-" + i + "xxx"), Optional.of(new byte[20]),
                    new byte[70])));
        }

        assertEquals(1, log.read(0, 1000, 199).records().size());
        assertEquals(2, log.read(0, 1000, 200).records().size());
    }

    @Test
    void shouldAlwaysReturnTheFirstRecordSoConsumersProgress() throws Exception {

        PartitionLog log = open();
        int max = BrokerLimits.DEFAULTS.maxValueBytes();
        log.append(List.of(sized(max)));
        log.append(List.of(sized(max)));
        log.append(List.of(sized(1)));

        PartitionLog.Fetched first = log.read(0, 1000, 1);

        assertEquals(List.of(0L), offsets(first));
        assertEquals(max, first.records().get(0).value().length);
        assertEquals(1, first.nextOffset());
        assertEquals(List.of(1L), offsets(log.read(1, 1000, BrokerLimits.MIB)));
        assertEquals(List.of(1L, 2L), offsets(log.read(1, 1000, BrokerLimits.MIB + 1)));
    }

    // ========================================================
    // Committed boundary and concurrency
    // ========================================================

    @Test
    void shouldNotReturnAnAppendBeforeItIsCommittedNorWaitForIt() throws Exception {

        ControlledChannel channel = new ControlledChannel(file());
        PartitionLog log = open(channel);
        appendValues(log, 3);

        channel.forceReleased = new CountDownLatch(1);
        channel.forceEntered = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<PartitionLog.Appended> append = executor.submit(() -> log.append(List.of(value("pending"))));
            assertTrue(channel.forceEntered.await(10, TimeUnit.SECONDS));

            // The frame is written to the file, but the append holds its lock in the force.
            assertTrue(Files.size(file()) > log.end().position());

            // A fetch that waited for the append would not finish while the force is held.
            PartitionLog.Fetched during = executor.submit(() -> log.read(0, 1000, ALL)).get(10, TimeUnit.SECONDS);

            assertEquals(List.of("v0", "v1", "v2"), values(during));
            assertEquals(3, during.logEndOffset());
            assertEquals(List.of(), executor.submit(() -> log.read(3, 1000, ALL)).get(10, TimeUnit.SECONDS).records());
            assertEquals(LogException.Reason.OFFSET_OUT_OF_RANGE,
                    executor.submit(() -> refused(log, 4)).get(10, TimeUnit.SECONDS));
            assertFalse(append.isDone());

            channel.forceEntered = null;
            channel.forceReleased.countDown();

            assertEquals(3, append.get(10, TimeUnit.SECONDS).baseOffset());
            assertEquals(List.of("pending"), values(log.read(3, 1000, ALL)));
        } finally {
            channel.forceReleased.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void shouldReadOrderedCommittedRecordsWhileAppendsContinue() throws Exception {

        PartitionLog log = open();
        int writers = 4;
        int batchesPerWriter = 60;
        AtomicBoolean writing = new AtomicBoolean(true);
        Map<Long, String> seen = new ConcurrentHashMap<>();
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(writers + 3);
        List<Future<?>> writersDone = new ArrayList<>();

        try {
            for (int w = 0; w < writers; w++) {
                int writer = w;
                writersDone.add(executor.submit(() -> {
                    for (int b = 0; b < batchesPerWriter; b++) {
                        int count = 1 + ThreadLocalRandom.current().nextInt(4);
                        List<RecordInput> batch = new ArrayList<>();
                        for (int r = 0; r < count; r++) {
                            batch.add(value("w" + writer + "-b" + b + "-r" + r));
                        }
                        log.append(batch);
                    }
                    return null;
                }));
            }

            List<Future<?>> readers = new ArrayList<>();

            for (int r = 0; r < 3; r++) {
                readers.add(executor.submit(() -> {
                    try {
                        while (writing.get()) {
                            long end = log.end().nextOffset();
                            long offset = end == 0 ? 0 : ThreadLocalRandom.current().nextLong(end + 1);
                            int maxRecords = 1 + ThreadLocalRandom.current().nextInt(20);
                            PartitionLog.Fetched fetched = log.read(offset, maxRecords, ALL);

                            assertTrue(fetched.records().size() <= maxRecords);
                            assertEquals(offset + fetched.records().size(), fetched.nextOffset());
                            assertTrue(fetched.nextOffset() <= fetched.logEndOffset());
                            assertTrue(fetched.logEndOffset() <= log.end().nextOffset());

                            for (int i = 0; i < fetched.records().size(); i++) {
                                Record record = fetched.records().get(i);
                                assertEquals(offset + i, record.offset());
                                String text = new String(record.value(), StandardCharsets.UTF_8);
                                String previous = seen.putIfAbsent(record.offset(), text);
                                assertTrue(previous == null || previous.equals(text),
                                        "An offset always holds the same record");
                            }
                        }
                    } catch (Throwable failure) {
                        failures.add(failure);
                    }
                    return null;
                }));
            }

            for (Future<?> writer : writersDone) {
                writer.get(60, TimeUnit.SECONDS);
            }
            writing.set(false);
            for (Future<?> reader : readers) {
                reader.get(60, TimeUnit.SECONDS);
            }
        } finally {
            writing.set(false);
            executor.shutdownNow();
        }

        assertEquals(List.of(), failures);

        List<Record> truth = log.readCommitted();
        assertEquals(log.end().nextOffset(), truth.size());

        for (Map.Entry<Long, String> entry : seen.entrySet()) {
            assertEquals(new String(truth.get(entry.getKey().intValue()).value(), StandardCharsets.UTF_8),
                    entry.getValue());
        }

        // A consumer that follows nextOffset sees every record once, in order.
        List<String> followed = new ArrayList<>();
        long next = 0;
        while (next < log.end().nextOffset()) {
            PartitionLog.Fetched fetched = log.read(next, 7, 64);
            followed.addAll(values(fetched));
            next = fetched.nextOffset();
        }

        assertEquals(truth.stream().map(r -> new String(r.value(), StandardCharsets.UTF_8)).toList(), followed);
        assertTrue(seen.size() > 0, "The readers fetched records while appends ran");
    }

    // ========================================================
    // Failures
    // ========================================================

    @Test
    void shouldRefuseAFencedPartition() throws Exception {

        PartitionLog log = appendValues(open(), 2);
        log.close();

        assertThrows(LogException.class, () -> log.append(List.of(value("x"))));

        assertEquals(PartitionLog.State.FENCED, log.state());
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 0));
    }

    @Test
    void shouldRefuseAPartitionQuarantinedAtStartup() throws Exception {

        appendValues(open(), 3).close();
        opened.clear();
        overwrite(RecordFrame.LENGTH_BYTES + 4, new byte[]{9});

        PartitionLog log = open();

        assertEquals(PartitionLog.State.QUARANTINED, log.state());
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 0));
    }

    @Test
    void shouldQuarantineWhenAFetchFindsADamagedRecord() throws Exception {

        List<RecordInput> records = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            records.add(value("v" + i));
        }

        PartitionLog log = open();
        for (RecordInput record : records) {
            log.append(List.of(record));
        }

        // The last byte of the value of offset 4 changes after the log was opened.
        long damaged = positionOf(records, 5) - 1;
        overwrite(damaged, new byte[]{'X'});
        byte[] before = Files.readAllBytes(file());

        assertEquals(List.of("v0", "v1", "v2", "v3"), values(log.read(0, 4, ALL)), "Records before it are read");
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 2));

        assertEquals(PartitionLog.State.QUARANTINED, log.state());
        assertEquals("The frame checksum does not match", log.damage());
        assertTrue(logs.contains("Partition invoices/0 is quarantined: The frame checksum does not match at byte "
                + positionOf(records, 4) + " found by a fetch; the log is left unchanged"), logs.toString());
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 0));
        assertEquals(LogException.Reason.UNAVAILABLE,
                assertThrows(LogException.class, () -> log.append(List.of(value("x")))).reason());
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    void shouldQuarantineWithoutWaitingForAnAppendInProgress() throws Exception {

        ControlledChannel channel = new ControlledChannel(file());
        PartitionLog log = open(channel);
        appendValues(log, 3);
        overwrite(Files.size(file()) - 1, new byte[]{'X'});

        channel.forceReleased = new CountDownLatch(1);
        channel.forceEntered = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<PartitionLog.Appended> append = executor.submit(() -> log.append(List.of(value("pending"))));
            assertTrue(channel.forceEntered.await(10, TimeUnit.SECONDS));

            assertEquals(LogException.Reason.UNAVAILABLE,
                    executor.submit(() -> refused(log, 0)).get(10, TimeUnit.SECONDS));
            assertEquals(PartitionLog.State.QUARANTINED, log.state());
            assertFalse(append.isDone());

            channel.forceEntered = null;
            channel.forceReleased.countDown();
            append.get(10, TimeUnit.SECONDS);
        } finally {
            channel.forceReleased.countDown();
            executor.shutdownNow();
        }

        assertEquals(LogException.Reason.UNAVAILABLE,
                assertThrows(LogException.class, () -> log.append(List.of(value("x")))).reason());
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MAX_VALUE, RecordFrame.MAX_LENGTH + 1, RecordFrame.MIN_LENGTH - 1, 1_000_000, -1})
    void shouldQuarantineOnAnImpossibleCommittedLengthWithoutAllocatingIt(int length) throws Exception {

        List<RecordInput> records = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            records.add(value("v" + i));
        }

        PartitionLog log = open();
        for (RecordInput record : records) {
            log.append(List.of(record));
        }

        overwrite(positionOf(records, 2), ByteBuffer.allocate(4).putInt(length).array());

        // Seeking to offset 4 passes the damaged length of offset 2.
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 4));
        assertEquals("The frame length is impossible", log.damage());
        assertEquals(PartitionLog.State.QUARANTINED, log.state());
        assertTrue(logs.contains("Partition invoices/0 is quarantined: The frame length is impossible at byte "
                + positionOf(records, 2) + " found by a fetch; the log is left unchanged"), logs.toString());
    }

    @Test
    void shouldRefuseAFailedReadWithoutQuarantine() throws Exception {

        ControlledChannel channel = new ControlledChannel(file());
        PartitionLog log = open(channel);
        appendValues(log, 3);

        channel.failReads = true;

        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, 0));
        assertTrue(logs.contains("Partition invoices/0: committed records could not be read: IOException"),
                logs.toString());
        assertEquals(PartitionLog.State.AVAILABLE, log.state());

        channel.failReads = false;

        assertEquals(List.of("v0", "v1", "v2"), values(log.read(0, 10, ALL)));
        assertTrue(logs.stream().noneMatch(line -> line.contains("injected")), "Exception messages stay out of logs");
    }
}
