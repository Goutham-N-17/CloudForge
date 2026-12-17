package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartitionLogTest {

    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long PLENTY = Long.MAX_VALUE;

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

    /** A channel of a real file whose writes and forces can be limited or made to fail. */
    static class FaultyChannel implements LogChannel {

        private final LogChannel delegate;

        volatile int maxBytesPerWrite = Integer.MAX_VALUE;
        volatile boolean writeNothing;
        volatile int failWriteAfterBytes = -1;
        volatile boolean failForce;
        final AtomicInteger writes = new AtomicInteger();
        final AtomicInteger forces = new AtomicInteger();
        volatile boolean closed;

        FaultyChannel(Path file) throws IOException {
            this.delegate = LogChannel.open(file);
        }

        @Override
        public int write(ByteBuffer source, long position) throws IOException {

            writes.incrementAndGet();

            if (writeNothing) {
                return 0;
            }

            int length = Math.min(source.remaining(), maxBytesPerWrite);

            if (failWriteAfterBytes >= 0) {
                length = Math.min(length, failWriteAfterBytes);
                if (length == 0) {
                    throw new IOException("injected");
                }
                failWriteAfterBytes -= length;
            }

            ByteBuffer part = source.duplicate().limit(source.position() + length);
            int written = delegate.write(part, position);
            source.position(source.position() + written);
            return written;
        }

        @Override
        public int read(ByteBuffer target, long position) throws IOException {
            return delegate.read(target, position);
        }

        @Override
        public void force() throws IOException {
            forces.incrementAndGet();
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
            closed = true;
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
        return open(BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS);
    }

    private PartitionLog open(BrokerLimits limits, SyncPolicy sync) throws IOException {
        PartitionLog log = PartitionLog.open(file(), "invoices/0", limits, sync, CLOCK, logs::add);
        opened.add(log);
        return log;
    }

    private PartitionLog open(LogChannel channel, BrokerLimits limits, SyncPolicy sync,
                              PartitionLog.FreeSpace freeSpace) throws IOException {
        PartitionLog log = PartitionLog.open(channel, "invoices/0", limits, sync, CLOCK, freeSpace, logs::add);
        opened.add(log);
        return log;
    }

    private FaultyChannel faulty() throws IOException {
        return new FaultyChannel(file());
    }

    private static BrokerLimits limits(long maxPartitionBytes, long minFreeDiskBytes) {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(), maxPartitionBytes,
                minFreeDiskBytes, d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    private static RecordInput record(String value) {
        return RecordInput.of(value.getBytes(StandardCharsets.UTF_8));
    }

    private static List<RecordInput> records(String prefix, int count) {
        List<RecordInput> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            records.add(new RecordInput(Optional.of(prefix + "-" + i),
                    Optional.of((prefix + i).getBytes(StandardCharsets.UTF_8)),
                    ("{\"n\":" + i + "}").getBytes(StandardCharsets.UTF_8)));
        }
        return records;
    }

    private static long frameBytes(List<RecordInput> records) {
        return records.stream().mapToLong(RecordFrame::size).sum();
    }

    private static LogException.Reason refused(PartitionLog log, List<RecordInput> records) {
        return assertThrows(LogException.class, () -> log.append(records)).reason();
    }

    private byte[] bytes() throws IOException {
        return Files.readAllBytes(file());
    }

    private void appendBytes(byte[] tail) throws IOException {
        Files.write(file(), tail, java.nio.file.StandardOpenOption.APPEND);
    }

    /** The encoded frame of a record at an offset, as the log writes it. */
    private static byte[] frame(long offset, RecordInput record) {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFrame.size(record));
        RecordFrame.encode(buffer, offset, NOW.toEpochMilli(), record);
        return buffer.array();
    }

    // ========================================================
    // Append
    // ========================================================

    @Test
    void shouldStartAnEmptyLogAtOffsetZero() throws Exception {

        PartitionLog log = open();

        assertEquals(new PartitionLog.End(0, 0), log.end());
        assertEquals(PartitionLog.State.AVAILABLE, log.state());
        assertNull(log.damage());
        assertEquals(List.of(), log.readCommitted());
    }

    @Test
    void shouldAssignConsecutiveOffsetsToBatches() throws Exception {

        PartitionLog log = open();
        List<RecordInput> first = records("a", 3);
        List<RecordInput> second = records("b", 2);

        PartitionLog.Appended a = log.append(first);
        PartitionLog.Appended b = log.append(second);

        assertEquals(new PartitionLog.Appended(0, 3, NOW.toEpochMilli()), a);
        assertEquals(new PartitionLog.Appended(3, 2, NOW.toEpochMilli()), b);
        assertEquals(2, a.lastOffset());
        assertEquals(4, b.lastOffset());
        assertEquals(new PartitionLog.End(5, frameBytes(first) + frameBytes(second)), log.end());
        assertEquals(log.end().position(), Files.size(file()));

        List<Record> stored = log.readCommitted();
        List<RecordInput> all = new ArrayList<>(first);
        all.addAll(second);

        assertEquals(5, stored.size());
        for (int i = 0; i < 5; i++) {
            assertEquals(i, stored.get(i).offset());
            assertEquals(NOW.toEpochMilli(), stored.get(i).timestamp());
            assertTrue(stored.get(i).holds(all.get(i)), "record " + i);
        }
    }

    @Test
    void shouldWriteExactlyTheEncodedFrames() throws Exception {

        PartitionLog log = open();
        RecordInput record = record("{\"id\":1}");

        log.append(List.of(record));

        assertArrayEquals(frame(0, record), bytes());
    }

    @Test
    void shouldContinueAfterARestart() throws Exception {

        PartitionLog first = open();
        first.append(records("a", 4));
        PartitionLog.End end = first.end();
        first.close();

        PartitionLog second = open();

        assertEquals(end, second.end());
        assertEquals(new PartitionLog.Appended(4, 1, NOW.toEpochMilli()), second.append(List.of(record("x"))));
        assertEquals(5, second.readCommitted().size());
        assertTrue(logs.stream().noneMatch(line -> line.contains("removed")), logs.toString());
    }

    @Test
    void shouldForceEveryAppendWithSyncAlways() throws Exception {

        FaultyChannel channel = faulty();
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> PLENTY);

        log.append(records("a", 5));
        log.append(records("b", 1));

        assertEquals(2, channel.forces.get());
    }

    @Test
    void shouldLeaveFlushingToTheSystemWithSyncOs() throws Exception {

        FaultyChannel channel = faulty();
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.OS, () -> PLENTY);

        log.append(records("a", 5));

        assertEquals(0, channel.forces.get());
        assertEquals(5, log.readCommitted().size());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 7, 36, 37})
    void shouldRetryShortWritesUntilTheBatchIsWritten(int bytesPerWrite) throws Exception {

        FaultyChannel channel = faulty();
        channel.maxBytesPerWrite = bytesPerWrite;
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> PLENTY);
        List<RecordInput> batch = records("a", 3);

        log.append(batch);

        long size = frameBytes(batch);
        assertEquals((int) ((size + bytesPerWrite - 1) / bytesPerWrite), channel.writes.get());
        assertEquals(size, Files.size(file()));

        List<Record> stored = log.readCommitted();
        for (int i = 0; i < 3; i++) {
            assertTrue(stored.get(i).holds(batch.get(i)));
        }
    }

    // ========================================================
    // Validation and limits
    // ========================================================

    @Test
    void shouldRefuseInvalidBatchesWithoutWriting() throws Exception {

        PartitionLog log = open();
        List<RecordInput> withNull = new ArrayList<>(records("a", 2));
        withNull.add(null);

        assertEquals(LogException.Reason.INVALID_BATCH, refused(log, List.of()));
        assertEquals(LogException.Reason.INVALID_BATCH, refused(log, records("a", 101)));
        assertEquals(LogException.Reason.INVALID_BATCH, refused(log, withNull));
        assertThrows(NullPointerException.class, () -> log.append(null));

        assertEquals(0, Files.size(file()));
        assertEquals(new PartitionLog.End(0, 0), log.end());
        assertEquals(PartitionLog.State.AVAILABLE, log.state());
    }

    @Test
    void shouldRefuseRecordsAndBatchesOverTheSizeLimits() throws Exception {

        PartitionLog log = open();
        int maxValue = BrokerLimits.DEFAULTS.maxValueBytes();
        int maxKey = BrokerLimits.DEFAULTS.maxKeyBytes();

        RecordInput value = RecordInput.of(new byte[maxValue + 1]);
        RecordInput key = new RecordInput(Optional.empty(), Optional.of(new byte[maxKey + 1]), new byte[1]);
        List<RecordInput> batch = Collections.nCopies(5, RecordInput.of(new byte[maxValue]));

        assertEquals(LogException.Reason.TOO_LARGE, refused(log, List.of(value)));
        assertEquals(LogException.Reason.TOO_LARGE, refused(log, List.of(key)));
        assertEquals(LogException.Reason.TOO_LARGE, refused(log, batch));
        assertEquals(0, Files.size(file()));

        // The largest record and a batch at the limit are accepted.
        log.append(List.of(new RecordInput(Optional.of("x".repeat(128)), Optional.of(new byte[maxKey]),
                new byte[maxValue])));
        log.append(Collections.nCopies(4, RecordInput.of(new byte[maxValue])));
        assertEquals(5, log.end().nextOffset());
    }

    @Test
    void shouldRefuseABatchThatWouldPassThePartitionLimit() throws Exception {

        // The smallest partition limit holds one largest batch.
        long partitionBytes = 5 * BrokerLimits.MIB;
        PartitionLog log = open(limits(partitionBytes, 0), SyncPolicy.OS);
        RecordInput record = RecordInput.of(new byte[100_000]);
        int fit = (int) (partitionBytes / RecordFrame.size(record));

        for (int i = 0; i < fit; i++) {
            log.append(List.of(record));
        }

        PartitionLog.End end = log.end();

        assertEquals(LogException.Reason.STORAGE_FULL, refused(log, List.of(record)));
        assertEquals(end, log.end());
        assertEquals(end.position(), Files.size(file()));
        assertEquals(PartitionLog.State.AVAILABLE, log.state());

        // A smaller record that still fits is accepted.
        long room = partitionBytes - end.position();
        log.append(List.of(RecordInput.of(new byte[(int) room - RecordFrame.OVERHEAD])));
        assertEquals(partitionBytes, Files.size(file()));
    }

    @Test
    void shouldRefuseABatchThatWouldLeaveTooLittleFreeDisk() throws Exception {

        AtomicInteger calls = new AtomicInteger();
        long minimum = 512 * BrokerLimits.MIB;
        List<RecordInput> batch = records("a", 2);
        long needed = frameBytes(batch);
        long[] usable = {minimum + needed - 1};
        PartitionLog log = open(faulty(), limits(BrokerLimits.GIB, minimum), SyncPolicy.ALWAYS, () -> {
            calls.incrementAndGet();
            return usable[0];
        });

        assertEquals(LogException.Reason.STORAGE_FULL, refused(log, batch));
        assertEquals(0, Files.size(file()));

        usable[0] = minimum + needed;
        log.append(batch);
        assertEquals(2, calls.get());
    }

    @Test
    void shouldRefuseWithoutFencingWhenTheFreeSpaceCannotBeRead() throws Exception {

        PartitionLog log = open(faulty(), BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> {
            throw new IOException("injected");
        });

        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, records("a", 1)));
        assertEquals(PartitionLog.State.AVAILABLE, log.state());
        assertTrue(logs.contains("Free space of partition invoices/0 could not be read: IOException"),
                logs.toString());
    }

    // ========================================================
    // Fencing
    // ========================================================

    @Test
    void shouldFenceThePartitionWhenAWriteFails() throws Exception {

        FaultyChannel channel = faulty();
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> PLENTY);
        log.append(records("a", 2));
        PartitionLog.End end = log.end();

        channel.failWriteAfterBytes = 20;

        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, records("b", 1)));
        assertEquals(PartitionLog.State.FENCED, log.state());
        assertEquals(end, log.end());
        assertTrue(logs.contains("Partition invoices/0 is fenced after a failed write: IOException; "
                + "offsets from 2 stay unused until restart"), logs.toString());

        channel.failWriteAfterBytes = -1;
        int writes = channel.writes.get();
        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, records("c", 1)));
        assertEquals(writes, channel.writes.get());

        // The restart removes the partial frame and resumes at offset 2.
        log.close();
        PartitionLog restarted = open();
        assertEquals(end, restarted.end());
        assertEquals(end.position(), Files.size(file()));
        assertEquals(2, restarted.append(records("d", 1)).baseOffset());
    }

    @Test
    void shouldFenceThePartitionWhenTheForceFails() throws Exception {

        FaultyChannel channel = faulty();
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> PLENTY);
        log.append(records("a", 1));
        channel.failForce = true;

        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, records("b", 1)));
        assertEquals(PartitionLog.State.FENCED, log.state());
        assertEquals(1, log.end().nextOffset());
        assertEquals(1, log.readCommitted().size());
    }

    @Test
    void shouldFenceThePartitionWhenWritesMakeNoProgress() throws Exception {

        FaultyChannel channel = faulty();
        PartitionLog log = open(channel, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, () -> PLENTY);
        channel.writeNothing = true;

        assertEquals(LogException.Reason.UNAVAILABLE, refused(log, records("a", 1)));
        assertEquals(PartitionLog.MAX_EMPTY_WRITES, channel.writes.get());
        assertEquals(PartitionLog.State.FENCED, log.state());
        assertEquals(0, channel.forces.get());
    }

    // ========================================================
    // Recovery
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 4, 8, 9, 10, 17, 18, 40, 65})
    void shouldRemoveAnIncompleteLastFrame(int written) throws Exception {

        PartitionLog first = open();
        first.append(records("a", 3));
        PartitionLog.End end = first.end();
        first.close();

        RecordInput next = records("b", 1).get(0);
        byte[] frame = frame(3, next);
        appendBytes(Arrays.copyOf(frame, Math.min(written, frame.length - 1)));

        PartitionLog restarted = open();

        assertEquals(end, restarted.end());
        assertEquals(PartitionLog.State.AVAILABLE, restarted.state());
        assertEquals(end.position(), Files.size(file()));
        assertTrue(logs.stream().anyMatch(line -> line.startsWith("Partition invoices/0: removed ")
                && line.endsWith(" bytes of an incomplete record at offset 3")), logs.toString());
        assertEquals(3, restarted.append(List.of(next)).baseOffset());
        assertArrayEquals(frame, Arrays.copyOfRange(bytes(), (int) end.position(), (int) Files.size(file())));
    }

    @Test
    void shouldRemoveAZeroFilledTail() throws Exception {

        PartitionLog first = open();
        first.append(records("a", 2));
        PartitionLog.End end = first.end();
        first.close();
        appendBytes(new byte[4096]);

        PartitionLog restarted = open();

        assertEquals(end, restarted.end());
        assertEquals(end.position(), Files.size(file()));
        assertEquals(PartitionLog.State.AVAILABLE, restarted.state());
    }

    @Test
    void shouldRemoveTheIncompleteTailOfAnEmptyLog() throws Exception {

        appendBytes(Arrays.copyOf(frame(0, record("x")), 12));

        PartitionLog log = open();

        assertEquals(new PartitionLog.End(0, 0), log.end());
        assertEquals(0, Files.size(file()));
        assertTrue(logs.contains("Partition invoices/0: removed 12 bytes of an incomplete record at offset 0"),
                logs.toString());
    }

    /** A log of three records, then damage; checks the log is quarantined and unchanged. */
    private void assertQuarantined(byte[] tail, String damage) throws Exception {

        PartitionLog first = open();
        first.append(records("a", 3));
        PartitionLog.End end = first.end();
        first.close();
        appendBytes(tail);
        byte[] before = bytes();

        PartitionLog restarted = open();

        assertEquals(PartitionLog.State.QUARANTINED, restarted.state());
        assertEquals(damage, restarted.damage());
        assertEquals(end, restarted.end());
        assertArrayEquals(before, bytes());
        assertEquals(LogException.Reason.UNAVAILABLE, refused(restarted, records("b", 1)));
        assertArrayEquals(before, bytes());
        assertTrue(logs.contains("Partition invoices/0 is quarantined: " + damage + " at byte "
                + end.position() + "; the log is left unchanged"), logs.toString());
    }

    @Test
    void shouldQuarantineAPartialFrameWithAnotherOffset() throws Exception {
        byte[] frame = frame(7, record("x"));
        assertQuarantined(Arrays.copyOf(frame, 20), "The frame offset is unexpected");
    }

    @Test
    void shouldQuarantineAPartialFrameWithAnotherVersion() throws Exception {
        byte[] frame = frame(3, record("x"));
        frame[8] = 2;
        assertQuarantined(Arrays.copyOf(frame, 9), "The frame version is not supported");
    }

    @Test
    void shouldQuarantineAPartialFrameWithOtherAttributes() throws Exception {
        byte[] frame = frame(3, record("x"));
        frame[9] = 4;
        assertQuarantined(Arrays.copyOf(frame, 10), "The frame attributes are not supported");
    }

    @Test
    void shouldQuarantineATailWithAnImpossibleLength() throws Exception {
        assertQuarantined(new byte[] {0, 0, 0, 5, 1, 2, 3}, "The frame length is impossible");
    }

    @Test
    void shouldQuarantineACompleteLastFrameWithABadChecksum() throws Exception {
        byte[] frame = frame(3, record("x"));
        frame[frame.length - 1] ^= 1;
        assertQuarantined(frame, "The frame checksum does not match");
    }

    @Test
    void shouldQuarantineATailLargerThanOneBatch() throws Exception {
        int size = (int) BrokerLimits.DEFAULTS.maxBatchFrameBytes() + 1;
        assertQuarantined(new byte[size], "The log has damaged data");
    }

    @Test
    void shouldQuarantineDamageInsideTheLog() throws Exception {

        PartitionLog first = open();
        List<RecordInput> batch = records("a", 3);
        first.append(batch);
        first.close();

        byte[] stored = bytes();
        int second = RecordFrame.size(batch.get(0));
        stored[second + 30] ^= 0x10;
        Files.write(file(), stored);

        PartitionLog restarted = open();

        assertEquals(PartitionLog.State.QUARANTINED, restarted.state());
        assertEquals("The frame checksum does not match", restarted.damage());
        assertEquals(new PartitionLog.End(1, second), restarted.end());
        assertArrayEquals(stored, bytes());
    }

    @Test
    void shouldCloseTheChannelWhenTheScanFails() throws Exception {

        FaultyChannel channel = new FaultyChannel(file()) {
            @Override
            public long size() throws IOException {
                throw new IOException("injected");
            }
        };

        assertThrows(IOException.class, () -> PartitionLog.open(channel, "invoices/0", BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, CLOCK, () -> PLENTY, logs::add));
        assertTrue(channel.closed);
    }

    @Test
    void shouldRequireItsArguments() throws Exception {

        FaultyChannel channel = faulty();

        assertThrows(NullPointerException.class, () -> PartitionLog.open(null, "p", BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, CLOCK, () -> PLENTY, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, null, BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, CLOCK, () -> PLENTY, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, "p", null,
                SyncPolicy.ALWAYS, CLOCK, () -> PLENTY, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, "p", BrokerLimits.DEFAULTS,
                null, CLOCK, () -> PLENTY, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, "p", BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, null, () -> PLENTY, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, "p", BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, CLOCK, null, logs::add));
        assertThrows(NullPointerException.class, () -> PartitionLog.open(channel, "p", BrokerLimits.DEFAULTS,
                SyncPolicy.ALWAYS, CLOCK, () -> PLENTY, null));
        channel.close();
    }

    @ParameterizedTest
    @EnumSource(SyncPolicy.class)
    void shouldRefuseAppendsAfterClose(SyncPolicy sync) throws Exception {

        PartitionLog log = open(BrokerLimits.DEFAULTS, sync);
        log.close();

        assertThrows(LogException.class, () -> log.append(records("a", 1)));
    }
}
