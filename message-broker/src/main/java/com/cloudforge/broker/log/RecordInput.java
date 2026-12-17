package com.cloudforge.broker.log;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

/**
 * A record to append: optional event ID, optional key and a value.
 * Keys and values are bytes; the event ID is visible ASCII.
 */
public final class RecordInput {

    private final String eventId;
    private final byte[] key;
    private final byte[] value;

    public RecordInput(Optional<String> eventId, Optional<byte[]> key, byte[] value) {

        Objects.requireNonNull(eventId, "Event ID is required");
        Objects.requireNonNull(key, "Key is required");
        Objects.requireNonNull(value, "Value is required");

        if (eventId.isPresent() && !isValidEventId(eventId.get())) {
            throw new IllegalArgumentException("The event ID must have 1 to 128 visible ASCII characters");
        }

        this.eventId = eventId.orElse(null);
        this.key = key.map(byte[]::clone).orElse(null);
        this.value = value.clone();
    }

    /** A record with a value only. */
    public static RecordInput of(byte[] value) {
        return new RecordInput(Optional.empty(), Optional.empty(), value);
    }

    /** Whether the text is 1 to 128 visible ASCII characters. */
    public static boolean isValidEventId(String eventId) {

        if (eventId == null || eventId.isEmpty() || eventId.length() > 128) {
            return false;
        }

        for (int i = 0; i < eventId.length(); i++) {
            char c = eventId.charAt(i);
            if (c < 0x21 || c > 0x7e) {
                return false;
            }
        }

        return true;
    }

    public Optional<String> eventId() {
        return Optional.ofNullable(eventId);
    }

    public Optional<byte[]> key() {
        return Optional.ofNullable(key).map(byte[]::clone);
    }

    public byte[] value() {
        return value.clone();
    }

    /** The key without a copy; never modified by the log. */
    byte[] rawKey() {
        return key;
    }

    /** The value without a copy; never modified by the log. */
    byte[] rawValue() {
        return value;
    }

    int eventIdBytes() {
        return eventId == null ? 0 : eventId.getBytes(StandardCharsets.US_ASCII).length;
    }

    int keyBytes() {
        return key == null ? 0 : key.length;
    }

    int valueBytes() {
        return value.length;
    }

    /** Event ID, key and value bytes, as counted against the batch limit. */
    int payloadBytes() {
        return eventIdBytes() + keyBytes() + valueBytes();
    }
}
