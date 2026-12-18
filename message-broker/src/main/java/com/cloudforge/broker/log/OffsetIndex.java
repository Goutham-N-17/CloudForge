package com.cloudforge.broker.log;

import java.util.Arrays;

/**
 * The sparse logical offset index of one partition log, kept in
 * memory only (ADR-203).
 *
 * <p>The index holds the offset and byte position of the first frame
 * at or after every {@link #INTERVAL_BYTES} of log, starting with the
 * frame at position 0. It is rebuilt from the log at every start, so
 * it can never be stale, and it only learns about committed frames,
 * so no entry ever points past the committed end.
 *
 * <p>One thread adds entries, the appender under the append lock or
 * the startup scan; fetches look entries up without a lock. Entries
 * are written into the arrays before the size that makes them
 * visible is published.
 */
public final class OffsetIndex {

    /** Bytes of log per index entry. */
    public static final int INTERVAL_BYTES = 64 * 1024;

    private static final int INITIAL_CAPACITY = 16;

    /** The entries visible to readers: the first size slots of the arrays. */
    private record View(long[] offsets, long[] positions, int size) {
    }

    private final int maxCapacity;

    private volatile View view;

    /** Position from which the next frame is indexed; written only by the single writer. */
    private long nextIndexedPosition;

    /**
     * An empty index whose arrays grow at most to the entries of a log
     * of the given size.
     */
    OffsetIndex(long maxLogBytes) {
        if (maxLogBytes < 0) {
            throw new IllegalArgumentException("The log size must not be negative");
        }
        this.maxCapacity = (int) Math.min(Integer.MAX_VALUE - 8, maxEntries(maxLogBytes));
        int initial = Math.min(INITIAL_CAPACITY, maxCapacity);
        this.view = new View(new long[initial], new long[initial], 0);
    }

    /**
     * Records a committed frame. The frame is indexed when it is the
     * first frame at or after the next interval boundary.
     *
     * @throws IllegalArgumentException when the frame does not follow
     *         the last indexed frame
     */
    void committed(long offset, long position) {

        if (position < nextIndexedPosition) {
            return;
        }

        View current = view;

        if (current.size() > 0 && (offset <= current.offsets()[current.size() - 1]
                || position <= current.positions()[current.size() - 1])) {
            throw new IllegalArgumentException("An index entry must follow the last entry");
        }

        long[] offsets = current.offsets();
        long[] positions = current.positions();

        if (current.size() == offsets.length) {
            int capacity = Math.max(offsets.length + 1, Math.min(offsets.length * 2, maxCapacity));
            offsets = Arrays.copyOf(offsets, capacity);
            positions = Arrays.copyOf(positions, capacity);
        }

        offsets[current.size()] = offset;
        positions[current.size()] = position;
        view = new View(offsets, positions, current.size() + 1);
        nextIndexedPosition = (position / INTERVAL_BYTES + 1) * INTERVAL_BYTES;
    }

    /**
     * The indexed entry with the greatest offset not above the given
     * one, as {offset, position}; {0, 0} when no entry is at or below
     * it, which is the start of every log.
     */
    long[] floor(long offset) {

        View current = view;
        int low = 0;
        int high = current.size() - 1;
        int found = -1;

        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (current.offsets()[middle] <= offset) {
                found = middle;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }

        return found < 0 ? new long[]{0, 0} : new long[]{current.offsets()[found], current.positions()[found]};
    }

    /** Number of entries. */
    public int size() {
        return view.size();
    }

    /** Bytes held by the entry arrays. */
    public long memoryBytes() {
        return 2L * Long.BYTES * view.offsets().length;
    }

    /** Largest number of entries a log of the given size can have. */
    public static long maxEntries(long logBytes) {
        return logBytes / INTERVAL_BYTES + 1;
    }
}
