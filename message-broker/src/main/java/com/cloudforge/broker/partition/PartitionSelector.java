package com.cloudforge.broker.partition;

import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Chooses the partition of a publish request.
 *
 * <p>Precedence: a partition named in the request, else the partition
 * of the record key, else the next partition in turn.
 *
 * <ul>
 *   <li>A key, also an empty one, maps to
 *       floorMod(Murmur3 x86 32-bit of the key bytes with seed 0,
 *       partition count). The partition count of a topic never
 *       changes, so a key keeps its partition across restarts.</li>
 *   <li>Requests without partition and key take the partitions of
 *       their topic in turn. Each topic has a counter that always
 *       holds the next partition, between 0 and the partition count
 *       minus 1, so it cannot overflow. Counters start at 0 when the
 *       broker starts.</li>
 * </ul>
 *
 * <p>Selection takes no lock: keyed selection is a pure function and
 * the counters are updated by compare-and-set. Order is kept within a
 * partition only; concurrent producers have no order among each
 * other.
 */
public final class PartitionSelector {

    /** Seed of the key hash; part of the contract, never changed. */
    public static final int KEY_HASH_SEED = 0;

    private final ConcurrentMap<UUID, AtomicInteger> counters = new ConcurrentHashMap<>();

    /**
     * The partition of a request to the topic.
     *
     * @param explicit the partition named in the request, if any
     * @param key      the record key, if any
     */
    public int select(Topic topic, OptionalInt explicit, Optional<byte[]> key) throws TopicException {

        Objects.requireNonNull(topic, "Topic is required");
        Objects.requireNonNull(explicit, "Explicit partition is required");
        Objects.requireNonNull(key, "Key is required");

        if (explicit.isPresent()) {
            return requireExisting(topic, explicit.getAsInt());
        }

        if (key.isPresent()) {
            return partitionOfKey(key.get(), topic.partitions());
        }

        return next(topic);
    }

    /** The partition of a key for a partition count. */
    public static int partitionOfKey(byte[] key, int partitions) {
        Objects.requireNonNull(key, "Key is required");
        return partitionOfHash(Murmur3.hash32(key, KEY_HASH_SEED), partitions);
    }

    /** A hash mapped to 0 to partitions - 1, also for negative hashes. */
    static int partitionOfHash(int hash, int partitions) {

        if (partitions < 1) {
            throw new IllegalArgumentException("The partition count must be positive");
        }

        return Math.floorMod(hash, partitions);
    }

    private static int requireExisting(Topic topic, int partition) throws TopicException {

        if (partition < 0) {
            throw new TopicException(TopicException.Reason.INVALID_PARTITION);
        }

        if (partition >= topic.partitions()) {
            throw new TopicException(TopicException.Reason.PARTITION_NOT_FOUND);
        }

        return partition;
    }

    private int next(Topic topic) {

        int partitions = topic.partitions();

        if (partitions == 1) {
            return 0;
        }

        AtomicInteger counter = counters.get(topic.id());

        if (counter == null) {
            counter = counters.computeIfAbsent(topic.id(), id -> new AtomicInteger());
        }

        return counter.getAndUpdate(current -> current + 1 >= partitions ? 0 : current + 1);
    }
}
