package com.cloudforge.broker.log;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Frames written by an implementation independent of this one: the
 * bytes and checksums were produced by a separate CRC32C
 * implementation from the format definition. The encoder must
 * produce them exactly and the decoder must read them back.
 */
class RecordFrameReferenceTest {

    private static final HexFormat HEX = HexFormat.of();

    private static final String FULL = "0000003e2bd9ca6a01000000000000000007000001a28371c10000086f726465722d3137"
            + "0000000a637573746f6d65722d340000000c7b22746f74616c223a34327d";

    private static final String EMPTY = "00000020582d0356010000000000000000000000000000000000ffffffffffff00000000";

    private static final String BINARY = "0000002417901176010000000100000000050000000000000001ffff00000000000000"
            + "0400ff800a";

    private static byte[] encode(long offset, long timestamp, RecordInput record) {
        ByteBuffer buffer = ByteBuffer.allocate(RecordFrame.size(record));
        RecordFrame.encode(buffer, offset, timestamp, record);
        return buffer.array();
    }

    private static Record decode(String hex, long offset) throws FrameException {
        byte[] frame = HEX.parseHex(hex);
        return RecordFrame.decode(ByteBuffer.wrap(frame, 4, frame.length - 4).slice(), offset);
    }

    @Test
    void shouldEncodeAFrameWithEveryField() throws Exception {

        RecordInput record = new RecordInput(Optional.of("order-17"),
                Optional.of("customer-4".getBytes(StandardCharsets.UTF_8)),
                "{\"total\":42}".getBytes(StandardCharsets.UTF_8));

        assertEquals(FULL, HEX.formatHex(encode(7, 1_797_501_600_000L, record)));

        Record decoded = decode(FULL, 7);
        assertEquals(1_797_501_600_000L, decoded.timestamp());
        assertEquals(Optional.of("order-17"), decoded.eventId());
        assertArrayEquals("customer-4".getBytes(StandardCharsets.UTF_8), decoded.key().orElseThrow());
        assertArrayEquals("{\"total\":42}".getBytes(StandardCharsets.UTF_8), decoded.value());
    }

    @Test
    void shouldEncodeTheSmallestFrame() throws Exception {

        assertEquals(EMPTY, HEX.formatHex(encode(0, 0, RecordInput.of(new byte[0]))));

        Record decoded = decode(EMPTY, 0);
        assertEquals(Optional.empty(), decoded.eventId());
        assertEquals(Optional.empty(), decoded.key());
        assertArrayEquals(new byte[0], decoded.value());
    }

    @Test
    void shouldEncodeBinaryDataAndALargeOffset() throws Exception {

        long offset = (1L << 40) + 5;
        byte[] value = {0, (byte) 0xff, (byte) 0x80, '\n'};
        RecordInput record = new RecordInput(Optional.empty(), Optional.of(new byte[0]), value);

        assertEquals(BINARY, HEX.formatHex(encode(offset, 1, record)));

        Record decoded = decode(BINARY, offset);
        assertArrayEquals(new byte[0], decoded.key().orElseThrow());
        assertArrayEquals(value, decoded.value());
    }
}
