package com.cloudforge.broker.log;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordInputTest {

    @ParameterizedTest
    @ValueSource(strings = {"a", "order-17", "!", "~", "A_b.c:d/e@f#1"})
    void shouldAcceptVisibleAsciiEventIds(String eventId) {
        assertTrue(RecordInput.isValidEventId(eventId));
        assertEquals(Optional.of(eventId), new RecordInput(Optional.of(eventId), Optional.empty(), new byte[0]).eventId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "order 17", "tab\t", "café", "line\n", "\u007f"})
    void shouldRefuseOtherEventIds(String eventId) {
        assertFalse(RecordInput.isValidEventId(eventId));
        assertThrows(IllegalArgumentException.class,
                () -> new RecordInput(Optional.of(eventId), Optional.empty(), new byte[0]));
    }

    @Test
    void shouldLimitEventIdsTo128Characters() {
        assertTrue(RecordInput.isValidEventId("x".repeat(128)));
        assertFalse(RecordInput.isValidEventId("x".repeat(129)));
        assertFalse(RecordInput.isValidEventId(null));
    }

    @Test
    void shouldCopyKeyAndValueOnTheWayInAndOut() {

        byte[] key = {1, 2};
        byte[] value = {3, 4};
        RecordInput input = new RecordInput(Optional.empty(), Optional.of(key), value);

        key[0] = 9;
        value[0] = 9;
        assertArrayEquals(new byte[] {1, 2}, input.key().orElseThrow());
        assertArrayEquals(new byte[] {3, 4}, input.value());

        input.key().orElseThrow()[1] = 9;
        input.value()[1] = 9;
        assertArrayEquals(new byte[] {1, 2}, input.key().orElseThrow());
        assertArrayEquals(new byte[] {3, 4}, input.value());
    }

    @Test
    void shouldCountThePayloadBytes() {

        RecordInput input = new RecordInput(Optional.of("abc"), Optional.of(new byte[5]), new byte[7]);

        assertEquals(3, input.eventIdBytes());
        assertEquals(5, input.keyBytes());
        assertEquals(7, input.valueBytes());
        assertEquals(15, input.payloadBytes());
        assertEquals(36 + 15, RecordFrame.size(input));
        assertEquals(0, RecordInput.of(new byte[0]).payloadBytes());
    }

    @Test
    void shouldRequireItsArguments() {
        assertThrows(NullPointerException.class, () -> new RecordInput(null, Optional.empty(), new byte[0]));
        assertThrows(NullPointerException.class, () -> new RecordInput(Optional.empty(), null, new byte[0]));
        assertThrows(NullPointerException.class, () -> new RecordInput(Optional.empty(), Optional.empty(), null));
        assertThrows(NullPointerException.class, () -> RecordInput.of(null));
    }

    @Test
    void shouldReturnCopiesFromARecord() throws Exception {

        RecordInput input = new RecordInput(Optional.empty(), Optional.of(new byte[] {1}), new byte[] {2});
        ByteBuffer frame = ByteBuffer.allocate(RecordFrame.size(input));
        RecordFrame.encode(frame, 0, 0, input);
        Record record = RecordFrame.decode(frame.flip().position(RecordFrame.LENGTH_BYTES).slice(), 0);

        record.key().orElseThrow()[0] = 9;
        record.value()[0] = 9;

        assertArrayEquals(new byte[] {1}, record.key().orElseThrow());
        assertArrayEquals(new byte[] {2}, record.value());
        assertEquals("Record[offset=0, timestamp=0]", record.toString());
    }
}
