package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.zip.CRC32C;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordFrameTest {

    private static final long TIMESTAMP = 1_797_501_600_000L;

    private static final RecordInput FULL = new RecordInput(Optional.of("order-17"),
            Optional.of("customer-4".getBytes(StandardCharsets.UTF_8)),
            "{\"total\":42}".getBytes(StandardCharsets.UTF_8));

    private static ByteBuffer encode(long offset, RecordInput record) {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFrame.size(record));
        RecordFrame.encode(buffer, offset, TIMESTAMP, record);
        assertFalse(buffer.hasRemaining());
        return buffer.flip();
    }

    /** The bytes after the length field. */
    private static ByteBuffer body(ByteBuffer frame) {
        return frame.duplicate().position(RecordFrame.LENGTH_BYTES).slice();
    }

    private static String refusal(ByteBuffer body, long offset) {
        return assertThrows(FrameException.class, () -> RecordFrame.decode(body, offset)).getMessage();
    }

    /** Writes a correct checksum after a field was changed on purpose. */
    private static void reseal(ByteBuffer frame) {
        CRC32C crc = new CRC32C();
        crc.update(frame.duplicate().position(8));
        frame.putInt(4, (int) crc.getValue());
    }

    // ========================================================
    // Layout
    // ========================================================

    @Test
    void shouldMatchTheFormatConstants() {
        assertEquals(36, RecordFrame.OVERHEAD);
        assertEquals(BrokerLimits.FRAME_OVERHEAD_BYTES, RecordFrame.OVERHEAD);
        assertEquals(32, RecordFrame.MIN_LENGTH);
        assertEquals(32 + 128 + 4_096 + 16 * 1_048_576, RecordFrame.MAX_LENGTH);
        assertEquals(1, RecordFrame.VERSION);
    }

    @Test
    void shouldWriteTheVersionOneLayoutInBigEndianOrder() {

        ByteBuffer frame = encode(9, FULL);
        int eventId = 8;
        int key = 10;
        int value = 12;

        assertEquals(36 + eventId + key + value, frame.remaining());
        assertEquals(frame.remaining() - 4, frame.getInt(0));
        assertEquals(1, frame.get(8));
        assertEquals(0, frame.get(9));
        assertEquals(9L, frame.getLong(10));
        assertEquals(TIMESTAMP, frame.getLong(18));
        assertEquals(eventId, frame.getShort(26));
        assertEquals("order-17", new String(frame.array(), 28, eventId, StandardCharsets.US_ASCII));
        assertEquals(key, frame.getInt(28 + eventId));
        assertEquals(value, frame.getInt(32 + eventId + key));
        assertEquals("{\"total\":42}",
                new String(frame.array(), 36 + eventId + key, value, StandardCharsets.UTF_8));

        // The first bytes in network order: length 62, then the checksum.
        assertEquals(0, frame.get(0));
        assertEquals(62, frame.get(3));

        CRC32C crc = new CRC32C();
        crc.update(frame.array(), 8, frame.remaining() - 8);
        assertEquals((int) crc.getValue(), frame.getInt(4));
    }

    @Test
    void shouldMarkAbsentFieldsWithMinusOne() {

        ByteBuffer frame = encode(0, RecordInput.of(new byte[0]));

        assertEquals(36, frame.remaining());
        assertEquals(32, frame.getInt(0));
        assertEquals(-1, frame.getShort(26));
        assertEquals(-1, frame.getInt(28));
        assertEquals(0, frame.getInt(32));
    }

    // ========================================================
    // Round trip
    // ========================================================

    @Test
    void shouldDecodeWhatItEncodes() throws Exception {

        Record record = RecordFrame.decode(body(encode(41, FULL)), 41);

        assertEquals(41, record.offset());
        assertEquals(TIMESTAMP, record.timestamp());
        assertEquals(Optional.of("order-17"), record.eventId());
        assertArrayEquals("customer-4".getBytes(StandardCharsets.UTF_8), record.key().orElseThrow());
        assertArrayEquals("{\"total\":42}".getBytes(StandardCharsets.UTF_8), record.value());
        assertTrue(record.holds(FULL));
    }

    @Test
    void shouldKeepAnEmptyKeyApartFromNoKey() throws Exception {

        RecordInput emptyKey = new RecordInput(Optional.empty(), Optional.of(new byte[0]), new byte[] {1});
        RecordInput noKey = new RecordInput(Optional.empty(), Optional.empty(), new byte[] {1});

        Record withEmptyKey = RecordFrame.decode(body(encode(0, emptyKey)), 0);
        Record withoutKey = RecordFrame.decode(body(encode(0, noKey)), 0);

        assertArrayEquals(new byte[0], withEmptyKey.key().orElseThrow());
        assertEquals(Optional.empty(), withoutKey.key());
        assertTrue(withEmptyKey.holds(emptyKey));
        assertFalse(withEmptyKey.holds(noKey));
    }

    @Test
    void shouldCarryBinaryValuesAndTheLargestEventId() throws Exception {

        byte[] value = new byte[256];
        for (int i = 0; i < value.length; i++) {
            value[i] = (byte) i;
        }
        String eventId = "~".repeat(128);
        RecordInput input = new RecordInput(Optional.of(eventId), Optional.empty(), value);

        Record record = RecordFrame.decode(body(encode(Long.MAX_VALUE - 1, input)), Long.MAX_VALUE - 1);

        assertArrayEquals(value, record.value());
        assertEquals(Optional.of(eventId), record.eventId());
    }

    // ========================================================
    // Damage
    // ========================================================

    @Test
    void shouldDetectEveryFlippedBit() {

        ByteBuffer frame = encode(3, FULL);
        int undetected = 0;

        for (int index = RecordFrame.LENGTH_BYTES; index < frame.remaining(); index++) {
            for (int bit = 0; bit < 8; bit++) {
                ByteBuffer damaged = ByteBuffer.wrap(frame.array().clone());
                damaged.put(index, (byte) (damaged.get(index) ^ (1 << bit)));
                try {
                    RecordFrame.decode(body(damaged), 3);
                    undetected++;
                } catch (FrameException expected) {
                    // Detected.
                }
            }
        }

        assertEquals(0, undetected);
    }

    @Test
    void shouldRefuseAnUnexpectedOffset() {
        assertEquals("The frame offset is unexpected", refusal(body(encode(3, FULL)), 4));
    }

    @Test
    void shouldRefuseAnotherVersionOrAttributes() {

        ByteBuffer version = encode(0, FULL);
        version.put(8, (byte) 2);
        reseal(version);
        assertEquals("The frame version is not supported", refusal(body(version), 0));

        ByteBuffer attributes = encode(0, FULL);
        attributes.put(9, (byte) 1);
        reseal(attributes);
        assertEquals("The frame attributes are not supported", refusal(body(attributes), 0));
    }

    @ParameterizedTest
    @ValueSource(ints = {-2, 0, 9, 129})
    void shouldRefuseAnInconsistentEventIdLength(int length) {

        ByteBuffer frame = encode(0, FULL);
        frame.putShort(26, (short) length);
        reseal(frame);

        assertEquals("The frame lengths are inconsistent", refusal(body(frame), 0));
    }

    @Test
    void shouldRefuseAnEventIdThatIsNotVisibleAscii() {

        ByteBuffer frame = encode(0, FULL);
        frame.put(28, (byte) ' ');
        reseal(frame);

        assertEquals("The frame lengths are inconsistent", refusal(body(frame), 0));
    }

    @ParameterizedTest
    @ValueSource(ints = {-2, 11, 4_097, Integer.MAX_VALUE})
    void shouldRefuseAnInconsistentKeyLength(int length) {

        ByteBuffer frame = encode(0, FULL);
        frame.putInt(36, length);
        reseal(frame);

        assertEquals("The frame lengths are inconsistent", refusal(body(frame), 0));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 11, 13})
    void shouldRefuseAValueLengthThatDoesNotEndTheFrame(int length) {

        ByteBuffer frame = encode(0, FULL);
        frame.putInt(32 + 8 + 10, length);
        reseal(frame);

        assertEquals("The frame lengths are inconsistent", refusal(body(frame), 0));
    }

    @Test
    void shouldRefuseImpossibleLengths() {
        assertEquals("The frame length is impossible", refusal(ByteBuffer.allocate(31), 0));
        assertEquals("The frame length is impossible", refusal(ByteBuffer.allocate(RecordFrame.MAX_LENGTH + 1), 0));
    }
}
