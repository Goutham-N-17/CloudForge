package com.cloudforge.broker.log;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/** A record read from a partition log. */
public final class Record {

    private final long offset;
    private final long timestamp;
    private final String eventId;
    private final byte[] key;
    private final byte[] value;

    Record(long offset, long timestamp, String eventId, byte[] key, byte[] value) {
        this.offset = offset;
        this.timestamp = timestamp;
        this.eventId = eventId;
        this.key = key;
        this.value = Objects.requireNonNull(value, "Value is required");
    }

    public long offset() {
        return offset;
    }

    /** Broker time of the append, in milliseconds since the epoch. */
    public long timestamp() {
        return timestamp;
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

    /** Whether the record holds the event ID, key and value of the input. */
    public boolean holds(RecordInput input) {
        return Objects.equals(eventId, input.eventId().orElse(null))
                && Arrays.equals(key, input.rawKey())
                && Arrays.equals(value, input.rawValue());
    }

    @Override
    public String toString() {
        return "Record[offset=" + offset + ", timestamp=" + timestamp + "]";
    }
}
