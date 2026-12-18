package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.CRC32C;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fault fixtures of the record log: truncated headers and
 * bodies, damaged complete frames, short and failing reads, and
 * failures around the force and the recovery itself.
 */
class RecoveryFaultFixturesTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T08:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temporary;

    private final List<String> logs = new CopyOnWriteArrayList<>();

    // ========================================================
    // Fixtures
    // ========================================================

    /** A channel of a real file whose reads, truncates and forces can be limited or made to fail. */
    static final class ScriptedChannel implements LogChannel {

        private final LogChannel delegate;

        int maxBytesPerRead = Integer.MAX_VALUE;
        long readsEndAt = -1;
        boolean failTruncate;
        boolean failForce;
        boolean closed;

        ScriptedChannel(Path file) throws IOException {
            this.delegate = LogChannel.open(file);
        }

        @Override
        public int write(ByteBuffer source, long position) throws IOException {
            return delegate.write(source, position);
        }

        @Override
        public int read(ByteBuffer target, long position) throws IOException {

            if (readsEndAt >= 0 && position >= readsEndAt) {
                return -1;
            }

            int length = Math.min(target.remaining(), maxBytesPerRead);
            ByteBuffer part = target.duplicate().limit(target.position() + length);
            int read = delegate.read(part, position);
            if (read > 0) {
                target.position(target.position() + read);
            }
            return read;
        }

        @Override
        public void force() throws IOException {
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
            if (failTruncate) {
                throw new IOException("injected");
            }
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
        return PartitionLog.open(file(), "fixtures/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK, logs::add);
    }

    private PartitionLog open(LogChannel channel) throws IOException {
        return PartitionLog.open(channel, "fixtures/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK,
                () -> Long.MAX_VALUE, logs::add);
    }

    private static RecordInput record(int n) {
        return new RecordInput(Optional.of("event-" + n), Optional.of(("key-" + n).getBytes(StandardCharsets.UTF_8)),
                ("{\"n\":" + n + "}").getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] frame(long offset, RecordInput record) {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFrame.size(record));
        RecordFrame.encode(buffer, offset, CLOCK.millis(), record);
        return buffer.array();
    }

    /** Writes complete frames of offsets 0 to count - 1 and returns the start of each frame. */
    private long[] writeRecords(int count) throws IOException, LogException {
        long[] starts = new long[count + 1];
        try (PartitionLog log = open()) {
            for (int n = 0; n < count; n++) {
                starts[n] = log.end().position();
                log.append(List.of(record(n)));
            }
            starts[count] = log.end().position();
        }
        return starts;
    }

    private void append(byte[] bytes) throws IOException {
        Files.write(file(), bytes, StandardOpenOption.APPEND);
    }

    /** Writes a correct checksum after a field of a frame was changed on purpose. */
    private static void reseal(byte[] frame) {
        CRC32C crc = new CRC32C();
        crc.update(frame, 8, frame.length - 8);
        ByteBuffer.wrap(frame).putInt(4, (int) crc.getValue());
    }

    // ========================================================
    // Truncated header or body
    // ========================================================

    @Test
    void shouldCutEveryTruncationOfTheLastFrame() throws Exception {

        long[] starts = writeRecords(3);
        byte[] valid = Files.readAllBytes(file());
        byte[] next = frame(3, record(3));

        for (int cut = 1; cut < next.length; cut++) {

            Files.write(file(), valid);
            append(Arrays.copyOf(next, cut));

            try (PartitionLog log = open()) {
                assertEquals(new PartitionLog.End(3, starts[3]), log.end(), "cut after " + cut + " bytes");
                assertEquals(PartitionLog.State.AVAILABLE, log.state(), "cut after " + cut + " bytes");
            }

            assertArrayEquals(valid, Files.readAllBytes(file()), "cut after " + cut + " bytes");
        }
    }

    @Test
    void shouldKeepTheCompleteFramesOfATornBatch() throws Exception {

        writeRecords(3);
        append(frame(3, record(3)));
        append(frame(4, record(4)));
        append(Arrays.copyOf(frame(5, record(5)), 20));

        try (PartitionLog log = open()) {

            List<Record> records = log.readCommitted();

            // Frames 3 and 4 are complete, so they are kept although
            // their batch was never acknowledged.
            assertEquals(5, log.end().nextOffset());
            assertTrue(records.get(3).holds(record(3)));
            assertTrue(records.get(4).holds(record(4)));
            assertEquals(5, log.append(List.of(record(5))).baseOffset());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void shouldResumeAfterTheLastValidRecordWhateverItsPosition(int records) throws Exception {

        long[] starts = writeRecords(records);
        append(new byte[] {0, 0});

        try (PartitionLog log = open()) {
            assertEquals(new PartitionLog.End(records, starts[records]), log.end());
            assertEquals(records, log.append(List.of(record(9))).baseOffset());
        }
    }

    // ========================================================
    // Damaged complete frames
    // ========================================================

    static Stream<Arguments> damagedFrames() {
        return Stream.of(
                Arguments.of("checksum byte", (Consumer<byte[]>) frame -> frame[5] ^= 0x01,
                        "The frame checksum does not match"),
                Arguments.of("value byte", (Consumer<byte[]>) frame -> frame[frame.length - 2] ^= 0x40,
                        "The frame checksum does not match"),
                Arguments.of("version 2", (Consumer<byte[]>) frame -> {
                    frame[8] = 2;
                    reseal(frame);
                }, "The frame version is not supported"),
                Arguments.of("attributes 1", (Consumer<byte[]>) frame -> {
                    frame[9] = 1;
                    reseal(frame);
                }, "The frame attributes are not supported"),
                Arguments.of("offset gap", (Consumer<byte[]>) frame -> {
                    ByteBuffer.wrap(frame).putLong(10, ByteBuffer.wrap(frame).getLong(10) + 1);
                    reseal(frame);
                }, "The frame offset is unexpected"),
                Arguments.of("offset repeated", (Consumer<byte[]>) frame -> {
                    ByteBuffer.wrap(frame).putLong(10, ByteBuffer.wrap(frame).getLong(10) - 1);
                    reseal(frame);
                }, "The frame offset is unexpected"),
                Arguments.of("key length", (Consumer<byte[]>) frame -> {
                    ByteBuffer buffer = ByteBuffer.wrap(frame);
                    int keyLengthAt = 28 + buffer.getShort(26);
                    buffer.putInt(keyLengthAt, buffer.getInt(keyLengthAt) + 1);
                    reseal(frame);
                }, "The frame lengths are inconsistent"));
    }

    @ParameterizedTest(name = "{0} in frame {3}")
    @MethodSource("damagedFramesAtEachPosition")
    void shouldQuarantineADamagedCompleteFrame(String name, Consumer<byte[]> damage, String message, int index)
            throws Exception {

        long[] starts = writeRecords(3);
        byte[] bytes = Files.readAllBytes(file());
        byte[] frame = Arrays.copyOfRange(bytes, (int) starts[index], (int) starts[index + 1]);
        damage.accept(frame);
        System.arraycopy(frame, 0, bytes, (int) starts[index], frame.length);
        Files.write(file(), bytes);

        try (PartitionLog log = open()) {
            assertEquals(PartitionLog.State.QUARANTINED, log.state());
            assertEquals(message, log.damage());
            assertEquals(new PartitionLog.End(index, starts[index]), log.end());
            assertEquals(LogException.Reason.UNAVAILABLE,
                    assertThrows(LogException.class, () -> log.append(List.of(record(9)))).reason());
        }

        assertArrayEquals(bytes, Files.readAllBytes(file()));
    }

    static Stream<Arguments> damagedFramesAtEachPosition() {
        return damagedFrames().flatMap(arguments -> Stream.of(0, 1, 2).map(index -> {
            Object[] values = arguments.get();
            return Arguments.of(values[0], values[1], values[2], index);
        }));
    }

    @Test
    void shouldQuarantineALengthBeyondTheFormatWithoutAllocatingIt() throws Exception {

        writeRecords(2);
        append(new byte[] {0x7f, (byte) 0xff, (byte) 0xff, (byte) 0xff, 1, 0, 0, 0});

        try (PartitionLog log = open()) {
            assertEquals(PartitionLog.State.QUARANTINED, log.state());
            assertEquals("The frame length is impossible", log.damage());
            assertEquals(2, log.end().nextOffset());
        }
    }

    @Test
    void shouldQuarantineFramesAfterDamageWithoutReadingThem() throws Exception {

        long[] starts = writeRecords(5);
        byte[] bytes = Files.readAllBytes(file());
        bytes[(int) starts[1] + 20] ^= 0x01;
        Files.write(file(), bytes);

        try (PartitionLog log = open()) {
            assertEquals(PartitionLog.State.QUARANTINED, log.state());
            assertEquals(new PartitionLog.End(1, starts[1]), log.end());
            assertEquals(1, log.readCommitted().size());
        }
    }

    // ========================================================
    // Short and failing reads
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 35})
    void shouldReadTheSameLogWithShortReads(int bytesPerRead) throws Exception {

        long[] starts = writeRecords(4);
        append(Arrays.copyOf(frame(4, record(4)), 30));

        ScriptedChannel channel = new ScriptedChannel(file());
        channel.maxBytesPerRead = bytesPerRead;

        try (PartitionLog log = open(channel)) {

            assertEquals(new PartitionLog.End(4, starts[4]), log.end());
            List<Record> records = log.readCommitted();

            for (int n = 0; n < 4; n++) {
                assertTrue(records.get(n).holds(record(n)));
            }
        }
    }

    @Test
    void shouldFailToOpenWhenTheLogEndsBeforeItsSize() throws Exception {

        long[] starts = writeRecords(3);
        ScriptedChannel channel = new ScriptedChannel(file());
        channel.readsEndAt = starts[1] + 10;

        IOException failure = assertThrows(IOException.class, () -> open(channel));

        assertEquals("The log ended before the expected bytes", failure.getMessage());
        assertTrue(channel.closed);
    }

    // ========================================================
    // Failures around the force and the recovery
    // ========================================================

    @Test
    void shouldKeepAFrameWrittenBeforeAFailedForceAfterRestart() throws Exception {

        writeRecords(2);
        ScriptedChannel channel = new ScriptedChannel(file());
        PartitionLog log = open(channel);
        channel.failForce = true;

        assertEquals(LogException.Reason.UNAVAILABLE,
                assertThrows(LogException.class, () -> log.append(List.of(record(2)))).reason());
        assertEquals(2, log.end().nextOffset());
        log.close();

        // The frame is complete on disk, so it is read again; it was
        // never acknowledged, so the producer may send it once more.
        try (PartitionLog restarted = open()) {
            assertEquals(3, restarted.end().nextOffset());
            assertTrue(restarted.readCommitted().get(2).holds(record(2)));
        }
    }

    @Test
    void shouldFailToOpenWhenTheTailCannotBeCut() throws Exception {

        writeRecords(2);
        append(Arrays.copyOf(frame(2, record(2)), 12));
        byte[] before = Files.readAllBytes(file());
        ScriptedChannel channel = new ScriptedChannel(file());
        channel.failTruncate = true;

        assertThrows(IOException.class, () -> open(channel));

        assertTrue(channel.closed);
        assertArrayEquals(before, Files.readAllBytes(file()));
    }

    @Test
    void shouldFailToOpenWhenTheCutCannotBeForced() throws Exception {

        writeRecords(2);
        append(Arrays.copyOf(frame(2, record(2)), 12));
        ScriptedChannel channel = new ScriptedChannel(file());
        channel.failForce = true;

        assertThrows(IOException.class, () -> open(channel));
        assertTrue(channel.closed);

        // The next start cuts the tail again.
        try (PartitionLog log = open()) {
            assertEquals(2, log.end().nextOffset());
            assertEquals(PartitionLog.State.AVAILABLE, log.state());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {RecordFrame.MAX_LENGTH + 1, 1_000_000, RecordFrame.MIN_LENGTH - 1})
    void shouldRefuseCommittedFramesWithAnImpossibleLengthWhenReading(int length) throws Exception {

        long[] starts = writeRecords(2);
        ScriptedChannel channel = new ScriptedChannel(file());

        try (PartitionLog log = open(channel)) {

            // The bytes change under the open log, as only damage after
            // the scan could do: beyond the format, past the committed
            // end, or below the smallest frame.
            byte[] bytes = Files.readAllBytes(file());
            ByteBuffer.wrap(bytes).putInt((int) starts[1], length);
            Files.write(file(), bytes);

            FrameException failure = assertThrows(FrameException.class, log::readCommitted);
            assertEquals("The frame length is impossible", failure.getMessage());
        }
    }

    @Test
    void shouldNotWriteWhenNothingWasDamaged() throws Exception {

        writeRecords(3);
        byte[] before = Files.readAllBytes(file());
        List<String> lines = new ArrayList<>();

        try (PartitionLog log = PartitionLog.open(file(), "fixtures/0", BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS,
                CLOCK, lines::add)) {
            assertEquals(3, log.end().nextOffset());
        }

        assertArrayEquals(before, Files.readAllBytes(file()));
        assertEquals(List.of(), lines);
    }
}
