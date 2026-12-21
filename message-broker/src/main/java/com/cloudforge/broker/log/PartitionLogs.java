package com.cloudforge.broker.log;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicRegistry;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The open partition logs of the broker, one channel per partition.
 *
 * <p>The logs of every stored topic are opened and checked at
 * startup; the logs of a topic created later are opened at their
 * first use. The number of open channels is bounded by the total
 * partition quota.
 */
public final class PartitionLogs implements RecordAppender, RecordReader, EndOffsets, AutoCloseable {

    private record Key(UUID topic, int partition) {
    }

    private final TopicRegistry registry;
    private final BrokerLimits limits;
    private final SyncPolicy sync;
    private final Clock clock;
    private final Consumer<String> log;

    private final Map<Key, PartitionLog> logs = new ConcurrentHashMap<>();

    private PartitionLogs(TopicRegistry registry, BrokerLimits limits, SyncPolicy sync, Clock clock,
                          Consumer<String> log) {
        this.registry = registry;
        this.limits = limits;
        this.sync = sync;
        this.clock = clock;
        this.log = log;
    }

    /** Opens and checks the log of every partition of every stored topic. */
    public static PartitionLogs open(TopicRegistry registry, BrokerLimits limits, SyncPolicy sync, Clock clock,
                                     Consumer<String> log) throws StorageException {

        Objects.requireNonNull(registry, "Topic registry is required");
        Objects.requireNonNull(limits, "Limits are required");
        Objects.requireNonNull(sync, "Sync policy is required");
        Objects.requireNonNull(clock, "Clock is required");
        Objects.requireNonNull(log, "Log is required");

        PartitionLogs opened = new PartitionLogs(registry, limits, sync, clock, log);

        try {
            for (Topic topic : registry.list(Principal.ADMIN)) {
                for (int partition = 0; partition < topic.partitions(); partition++) {
                    opened.logs.put(new Key(topic.id(), partition), opened.openLog(topic, partition));
                }
            }
        } catch (IOException | RuntimeException exception) {
            opened.close();
            throw new StorageException("A partition log could not be opened", exception);
        }

        return opened;
    }

    /** The log of a partition of a topic of the registry. */
    public PartitionLog log(Topic topic, int partition) throws LogException {

        Objects.requireNonNull(topic, "Topic is required");

        if (partition < 0 || partition >= topic.partitions()) {
            throw new IllegalArgumentException("The partition is not part of the topic");
        }

        Key key = new Key(topic.id(), partition);
        PartitionLog existing = logs.get(key);

        if (existing != null) {
            return existing;
        }

        synchronized (this) {

            existing = logs.get(key);

            if (existing != null) {
                return existing;
            }

            try {
                PartitionLog opened = openLog(topic, partition);
                logs.put(key, opened);
                return opened;
            } catch (IOException | RuntimeException exception) {
                log.accept("Partition " + label(topic, partition) + " could not be opened: "
                        + exception.getClass().getSimpleName());
                throw new LogException(LogException.Reason.UNAVAILABLE);
            }
        }
    }

    @Override
    public PartitionLog.Appended append(Topic topic, int partition, List<RecordInput> records) throws LogException {
        return log(topic, partition).append(records);
    }

    @Override
    public PartitionLog.Fetched read(Topic topic, int partition, long offset, int maxRecords, int maxBytes)
            throws LogException {
        return log(topic, partition).read(offset, maxRecords, maxBytes);
    }

    private PartitionLog openLog(Topic topic, int partition) throws IOException {
        return PartitionLog.open(registry.partitionLogFile(topic, partition), label(topic, partition),
                limits, sync, clock, log);
    }

    private static String label(Topic topic, int partition) {
        return topic.name() + "/" + partition;
    }

    @Override
    public long endOffset(Topic topic, int partition) throws LogException {
        return log(topic, partition).end().nextOffset();
    }

    /** Entries of the offset indexes of all open partition logs. */
    public long indexEntries() {
        return logs.values().stream().mapToLong(log -> log.index().size()).sum();
    }

    /** Number of open partition logs. */
    public int openCount() {
        return logs.size();
    }

    /**
     * Number of open partitions that refuse appends: quarantined at
     * startup or fenced after a failed write. Read for every health
     * request; it never names a topic.
     */
    public long unavailableCount() {
        return logs.values().stream().filter(log -> log.state() != PartitionLog.State.AVAILABLE).count();
    }

    /** Number of partitions quarantined at startup. */
    public long quarantinedCount() {
        return logs.values().stream().filter(log -> log.state() == PartitionLog.State.QUARANTINED).count();
    }

    @Override
    public synchronized void close() {
        logs.values().forEach(PartitionLog::close);
        logs.clear();
    }
}
