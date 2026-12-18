package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The append-only record log of one partition.
 *
 * <p>Appends are serialized by a lock of the partition. Under it the
 * broker assigns the next offsets, encodes the batch, writes it at
 * the end of the log until every byte is written and, with the sync
 * policy always, forces it to the device. Only then is the new end
 * published to readers and the append acknowledged. A failed write
 * or force fences the partition until the broker restarts, so an
 * offset whose bytes may be on disk is never given to another
 * record.
 *
 * <p>At open the log is read from the start and every frame is
 * checked. The end of the last valid frame becomes the end of the
 * log. Bytes after it that are a provably incomplete frame, no more
 * than one largest batch, are cut off; anything else quarantines the
 * partition without changing the file.
 */
public final class PartitionLog implements AutoCloseable {

    /** Name of the log file in the directory of its partition. */
    public static final String FILE_NAME = "partition.log";

    /** Consecutive writes without progress after which a write fails. */
    static final int MAX_EMPTY_WRITES = 16;

    /** The state of a partition. */
    public enum State {
        /** Accepts appends and reads. */
        AVAILABLE,
        /** A write or force failed; refuses appends until restart. */
        FENCED,
        /** Damage was found at open; refuses appends and reads. */
        QUARANTINED
    }

    /** Free space of the storage device; replaced in tests. */
    @FunctionalInterface
    public interface FreeSpace {
        long usableBytes() throws IOException;
    }

    /** The end of the committed log: the next offset and its byte position. */
    public record End(long nextOffset, long position) {
    }

    /** An acknowledged append: the first offset, the record count and the broker time. */
    public record Appended(long baseOffset, int count, long timestamp) {

        public long lastOffset() {
            return baseOffset + count - 1;
        }
    }

    private final String name;
    private final LogChannel channel;
    private final BrokerLimits limits;
    private final SyncPolicy sync;
    private final Clock clock;
    private final FreeSpace freeSpace;
    private final Consumer<String> log;

    private final ReentrantLock appendLock = new ReentrantLock();

    private volatile End end;
    private volatile State state;
    private volatile String damage;

    private PartitionLog(String name, LogChannel channel, BrokerLimits limits, SyncPolicy sync, Clock clock,
                         FreeSpace freeSpace, Consumer<String> log, End end, State state, String damage) {
        this.name = name;
        this.channel = channel;
        this.limits = limits;
        this.sync = sync;
        this.clock = clock;
        this.freeSpace = freeSpace;
        this.log = log;
        this.end = end;
        this.state = state;
        this.damage = damage;
    }

    /**
     * Opens the log file of a partition and recovers its end.
     *
     * @param name a label for log messages, such as "invoices/0"
     */
    public static PartitionLog open(Path file, String name, BrokerLimits limits, SyncPolicy sync, Clock clock,
                                    Consumer<String> log) throws IOException {

        FileStore store = Files.getFileStore(file);
        return open(LogChannel.open(file), name, limits, sync, clock, store::getUsableSpace, log);
    }

    static PartitionLog open(LogChannel channel, String name, BrokerLimits limits, SyncPolicy sync, Clock clock,
                             FreeSpace freeSpace, Consumer<String> log) throws IOException {

        Objects.requireNonNull(channel, "Channel is required");
        Objects.requireNonNull(name, "Name is required");
        Objects.requireNonNull(limits, "Limits are required");
        Objects.requireNonNull(sync, "Sync policy is required");
        Objects.requireNonNull(clock, "Clock is required");
        Objects.requireNonNull(freeSpace, "Free space is required");
        Objects.requireNonNull(log, "Log is required");

        try {
            Scan scan = scan(channel, limits);

            if (scan.damage() != null) {
                log.accept("Partition " + name + " is quarantined: " + scan.damage() + " at byte "
                        + scan.end().position() + "; the log is left unchanged");
                return new PartitionLog(name, channel, limits, sync, clock, freeSpace, log,
                        scan.end(), State.QUARANTINED, scan.damage());
            }

            long size = channel.size();

            if (size > scan.end().position()) {
                channel.truncate(scan.end().position());
                channel.force();
                log.accept("Partition " + name + ": removed " + (size - scan.end().position())
                        + " bytes of an incomplete record at offset " + scan.end().nextOffset());
            }

            return new PartitionLog(name, channel, limits, sync, clock, freeSpace, log,
                    scan.end(), State.AVAILABLE, null);

        } catch (IOException | RuntimeException exception) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // The open failed already.
            }
            throw exception;
        }
    }

    // ========================================================
    // Append
    // ========================================================

    /**
     * Appends a batch as consecutive records and acknowledges it at
     * the durability point of the sync policy.
     */
    public Appended append(List<RecordInput> records) throws LogException {

        Objects.requireNonNull(records, "Records are required");

        int frameBytes = validate(records);

        appendLock.lock();

        try {
            if (state != State.AVAILABLE) {
                throw new LogException(LogException.Reason.UNAVAILABLE);
            }

            End current = end;

            if (current.position() + frameBytes > limits.maxPartitionBytes()) {
                throw new LogException(LogException.Reason.STORAGE_FULL);
            }

            requireFreeSpace(frameBytes);

            long timestamp = clock.millis();
            ByteBuffer batch = ByteBuffer.allocate(frameBytes);

            for (int i = 0; i < records.size(); i++) {
                RecordFrame.encode(batch, current.nextOffset() + i, timestamp, records.get(i));
            }

            batch.flip();

            try {
                writeFully(batch, current.position());

                if (sync == SyncPolicy.ALWAYS) {
                    channel.force();
                }
            } catch (IOException | RuntimeException exception) {
                state = State.FENCED;
                log.accept("Partition " + name + " is fenced after a failed write: "
                        + exception.getClass().getSimpleName() + "; offsets from " + current.nextOffset()
                        + " stay unused until restart");
                throw new LogException(LogException.Reason.UNAVAILABLE);
            }

            end = new End(current.nextOffset() + records.size(), current.position() + frameBytes);

            return new Appended(current.nextOffset(), records.size(), timestamp);

        } finally {
            appendLock.unlock();
        }
    }

    private int validate(List<RecordInput> records) throws LogException {

        if (records.isEmpty() || records.size() > limits.maxBatchRecords()) {
            throw new LogException(LogException.Reason.INVALID_BATCH);
        }

        long payload = 0;
        long frames = 0;

        for (RecordInput record : records) {

            if (record == null) {
                throw new LogException(LogException.Reason.INVALID_BATCH);
            }

            if (record.valueBytes() > limits.maxValueBytes() || record.keyBytes() > limits.maxKeyBytes()) {
                throw new LogException(LogException.Reason.TOO_LARGE);
            }

            payload += record.payloadBytes();
            frames += RecordFrame.size(record);
        }

        if (payload > limits.maxBatchBytes()) {
            throw new LogException(LogException.Reason.TOO_LARGE);
        }

        return Math.toIntExact(frames);
    }

    private void requireFreeSpace(int frameBytes) throws LogException {

        long usable;

        try {
            usable = freeSpace.usableBytes();
        } catch (IOException | RuntimeException exception) {
            log.accept("Free space of partition " + name + " could not be read: "
                    + exception.getClass().getSimpleName());
            throw new LogException(LogException.Reason.UNAVAILABLE);
        }

        if (usable - frameBytes < limits.minFreeDiskBytes()) {
            throw new LogException(LogException.Reason.STORAGE_FULL);
        }
    }

    private void writeFully(ByteBuffer batch, long position) throws IOException {

        long next = position;
        int empty = 0;

        while (batch.hasRemaining()) {

            int written = channel.write(batch, next);

            if (written > 0) {
                next += written;
                empty = 0;
            } else if (++empty >= MAX_EMPTY_WRITES) {
                throw new IOException("The write makes no progress");
            }
        }
    }

    // ========================================================
    // State and reading
    // ========================================================

    /** The committed end: records below it are complete and acknowledged. */
    public End end() {
        return end;
    }

    public State state() {
        return state;
    }

    /** What was found damaged, when the partition is quarantined. */
    public String damage() {
        return damage;
    }

    /**
     * Reads the committed records from the start of the log, for
     * verification. A bounded fetch follows in D5.07.
     */
    List<Record> readCommitted() throws IOException, FrameException {

        End committed = end;
        List<Record> records = new ArrayList<>();
        long position = 0;

        while (position < committed.position()) {
            ByteBuffer length = readExactly(channel, position, RecordFrame.LENGTH_BYTES);
            int frameLength = length.getInt();

            // The length is checked before anything is allocated for it.
            if (frameLength < RecordFrame.MIN_LENGTH || frameLength > RecordFrame.MAX_LENGTH
                    || position + RecordFrame.LENGTH_BYTES + frameLength > committed.position()) {
                throw new FrameException("The frame length is impossible");
            }

            ByteBuffer frame = readExactly(channel, position + RecordFrame.LENGTH_BYTES, frameLength);
            records.add(RecordFrame.decode(frame, records.size()));
            position += RecordFrame.LENGTH_BYTES + frameLength;
        }

        return records;
    }

    @Override
    public void close() {
        appendLock.lock();
        try {
            channel.close();
        } catch (IOException ignored) {
            // Every acknowledged append was already written.
        } finally {
            appendLock.unlock();
        }
    }

    // ========================================================
    // Recovery scan
    // ========================================================

    /** The valid part of a log and, when found, the damage after it. */
    record Scan(End end, String damage) {
    }

    static Scan scan(LogChannel channel, BrokerLimits limits) throws IOException {

        long size = channel.size();
        long position = 0;
        long nextOffset = 0;

        while (position < size) {

            long remaining = size - position;

            if (remaining < RecordFrame.LENGTH_BYTES) {
                return tail(channel, position, nextOffset, remaining, limits, null);
            }

            int frameLength = readExactly(channel, position, RecordFrame.LENGTH_BYTES).getInt();

            if (frameLength < RecordFrame.MIN_LENGTH || frameLength > RecordFrame.MAX_LENGTH) {
                return tail(channel, position, nextOffset, remaining, limits, frameLength);
            }

            if (remaining - RecordFrame.LENGTH_BYTES < frameLength) {
                return tail(channel, position, nextOffset, remaining, limits, frameLength);
            }

            ByteBuffer frame = readExactly(channel, position + RecordFrame.LENGTH_BYTES, frameLength);

            try {
                RecordFrame.decode(frame, nextOffset);
            } catch (FrameException exception) {
                return new Scan(new End(nextOffset, position), exception.getMessage());
            }

            position += RecordFrame.LENGTH_BYTES + frameLength;
            nextOffset++;
        }

        return new Scan(new End(nextOffset, position), null);
    }

    /**
     * Decides about the bytes after the last valid frame. They are an
     * incomplete record when they are no more than one largest batch
     * and are either all zero or the start of a frame whose header
     * fields that are present agree with the next offset.
     */
    private static Scan tail(LogChannel channel, long position, long nextOffset, long remaining,
                             BrokerLimits limits, Integer frameLength) throws IOException {

        End valid = new End(nextOffset, position);

        if (remaining > limits.maxBatchFrameBytes()) {
            return new Scan(valid, "The log has damaged data");
        }

        ByteBuffer bytes = readExactly(channel, position, (int) remaining);

        if (isAllZero(bytes.duplicate())) {
            return new Scan(valid, null);
        }

        if (frameLength != null && (frameLength < RecordFrame.MIN_LENGTH || frameLength > RecordFrame.MAX_LENGTH)) {
            return new Scan(valid, "The frame length is impossible");
        }

        // Header after the length: checksum (4), version (1), attributes (1), offset (8).
        int header = RecordFrame.LENGTH_BYTES + 4;

        if (remaining > header && bytes.get(header) != RecordFrame.VERSION) {
            return new Scan(valid, "The frame version is not supported");
        }

        if (remaining > header + 1 && bytes.get(header + 1) != 0) {
            return new Scan(valid, "The frame attributes are not supported");
        }

        if (remaining >= header + 2 + 8 && bytes.getLong(header + 2) != nextOffset) {
            return new Scan(valid, "The frame offset is unexpected");
        }

        return new Scan(valid, null);
    }

    private static boolean isAllZero(ByteBuffer bytes) {
        while (bytes.hasRemaining()) {
            if (bytes.get() != 0) {
                return false;
            }
        }
        return true;
    }

    static ByteBuffer readExactly(LogChannel channel, long position, int length) throws IOException {

        ByteBuffer buffer = ByteBuffer.allocate(length);
        long next = position;

        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, next);
            if (read < 0) {
                throw new IOException("The log ended before the expected bytes");
            }
            next += read;
        }

        return buffer.flip();
    }
}
