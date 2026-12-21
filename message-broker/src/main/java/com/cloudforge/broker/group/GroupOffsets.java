package com.cloudforge.broker.group;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.Record;
import com.cloudforge.broker.log.RecordInput;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.AtomicFiles;
import com.cloudforge.broker.storage.StorageException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * The committed offsets of consumer groups (ADR-204).
 *
 * <p>A committed offset is the next offset a group reads, scoped by
 * client, group, topic and partition. Every commit is one record of
 * the journal offsets.log, in the record format of the partition
 * logs, forced before the commit is acknowledged, so a commit applies
 * completely or not at all. The journal is replayed at startup and
 * rewritten in compacted form when it grows beyond its threshold.
 *
 * <p>Commits are serialized: the check that no offset moves backwards
 * and the append happen under one lock, so a late or repeated commit
 * can never undo progress. Reads take no lock; they see the offsets
 * of a group and topic as one unit, before or after a commit.
 */
public final class GroupOffsets implements AutoCloseable {

    public static final String FILE_NAME = "offsets.log";

    /** Name of the compacted journal while it is written. */
    static final String COMPACT_FILE_NAME = FILE_NAME + ".compact";

    /** Journal size above which it is compacted. */
    public static final long COMPACT_BYTES = 16 * BrokerLimits.MIB;

    private static final Set<PosixFilePermission> PRIVATE_FILE =
            Set.copyOf(PosixFilePermissions.fromString("rw-------"));

    private static final Set<String> RECORD_FIELDS = Set.of("client", "group", "topic", "offsets");

    /** Journal records per append while compacting, and their bytes at most. */
    private static final int COMPACT_BATCH_RECORDS = 100;
    private static final int COMPACT_BATCH_BYTES = (int) BrokerLimits.MIB;

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** The offsets of one client's group for one topic. */
    record Scope(ResourceName client, ResourceName group, UUID topic) {
    }

    /** Why a commit was refused; nothing was stored. */
    public static final class OffsetException extends Exception {

        public enum Reason {

            /** An offset is lower than the committed one. */
            REGRESSION,

            /** The journal has no room under the storage limits. */
            STORAGE_FULL,

            /** The journal failed and refuses commits until restart. */
            UNAVAILABLE
        }

        private final Reason reason;

        OffsetException(Reason reason) {
            super(reason.name(), null, false, false);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    private final Path directory;
    private final BrokerLimits limits;
    private final Clock clock;
    private final Consumer<String> log;
    private final long compactBytes;

    private final ReentrantLock commitLock = new ReentrantLock();
    private final Map<Scope, SortedMap<Integer, Long>> committed = new ConcurrentHashMap<>();

    /** The open journal; none after a compaction that could not reopen it. Guarded by commitLock. */
    private PartitionLog journal;

    /** Journal size right after the last compaction or the open. Guarded by commitLock. */
    private long baseSize;

    private GroupOffsets(Path directory, BrokerLimits limits, Clock clock, Consumer<String> log, long compactBytes) {
        this.directory = directory;
        this.limits = limits;
        this.clock = clock;
        this.log = log;
        this.compactBytes = compactBytes;
    }

    /**
     * Opens the journal in the data directory, creating it when
     * missing, and replays it. A damaged journal stops the start.
     */
    public static GroupOffsets open(Path directory, BrokerLimits configured, Clock clock, Consumer<String> log)
            throws StorageException {
        return open(directory, configured, clock, log, COMPACT_BYTES);
    }

    static GroupOffsets open(Path directory, BrokerLimits configured, Clock clock, Consumer<String> log,
                             long compactBytes) throws StorageException {

        Objects.requireNonNull(directory, "Directory is required");
        Objects.requireNonNull(configured, "Limits are required");
        Objects.requireNonNull(clock, "Clock is required");
        Objects.requireNonNull(log, "Log is required");

        GroupOffsets offsets = new GroupOffsets(directory, journalLimits(configured), clock, log, compactBytes);

        try {
            // A compaction that stopped before its rename left the journal itself complete.
            Files.deleteIfExists(directory.resolve(COMPACT_FILE_NAME));

            Path file = directory.resolve(FILE_NAME);

            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                Files.createFile(file, PosixFilePermissions.asFileAttribute(PRIVATE_FILE));
                AtomicFiles.forceDirectory(directory);
            } else if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || !Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS).equals(PRIVATE_FILE)) {
                throw new StorageException("The consumer-group offsets file is not valid");
            }

            PartitionLog journal = PartitionLog.open(file, FILE_NAME, offsets.limits, SyncPolicy.ALWAYS, clock, log);

            if (journal.state() != PartitionLog.State.AVAILABLE) {
                journal.close();
                throw new StorageException("The consumer-group offsets are damaged");
            }

            offsets.journal = journal;
            offsets.replay();
            offsets.baseSize = journal.end().position();
            return offsets;

        } catch (StorageException exception) {
            offsets.close();
            throw exception;
        } catch (IOException | RuntimeException exception) {
            offsets.close();
            throw new StorageException("The consumer-group offsets could not be opened", exception);
        }
    }

    /**
     * Limits for the journal: records of up to 1 MiB whatever the
     * record limits of topics are, and the free disk minimum of the
     * broker.
     */
    static BrokerLimits journalLimits(BrokerLimits configured) {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(), d.maxPartitionBytes(),
                configured.minFreeDiskBytes(), d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    private void replay() throws StorageException {

        long next = 0;
        long end = journal.end().nextOffset();

        try {
            while (next < end) {
                PartitionLog.Fetched fetched = journal.read(next, 1_000, Long.MAX_VALUE);
                for (Record record : fetched.records()) {
                    apply(decode(record.value()));
                }
                next = fetched.nextOffset();
            }
        } catch (LogException exception) {
            throw new StorageException("The consumer-group offsets could not be read", exception);
        }
    }

    // ========================================================
    // Commit and read
    // ========================================================

    /**
     * Commits the next offsets of a group for partitions of a topic.
     * Offsets equal to the committed ones succeed without a change; an
     * offset lower than the committed one refuses the whole commit.
     *
     * @return the committed offsets of the group for the topic after the commit
     */
    public SortedMap<Integer, Long> commit(ResourceName client, ResourceName group, UUID topic,
                                           SortedMap<Integer, Long> offsets) throws OffsetException {

        Scope scope = new Scope(Objects.requireNonNull(client, "Client is required"),
                Objects.requireNonNull(group, "Group is required"), Objects.requireNonNull(topic, "Topic is required"));

        if (offsets.isEmpty() || offsets.keySet().stream().anyMatch(p -> p < 0)
                || offsets.values().stream().anyMatch(o -> o < 0)) {
            throw new IllegalArgumentException("The offsets are not valid");
        }

        commitLock.lock();

        try {
            SortedMap<Integer, Long> current = committed.getOrDefault(scope, Collections.emptySortedMap());
            boolean changed = false;

            for (Map.Entry<Integer, Long> entry : offsets.entrySet()) {
                Long known = current.get(entry.getKey());
                if (known != null && entry.getValue() < known) {
                    throw new OffsetException(OffsetException.Reason.REGRESSION);
                }
                if (known == null || entry.getValue() > known) {
                    changed = true;
                }
            }

            if (!changed) {
                return current;
            }

            if (journal == null) {
                throw new OffsetException(OffsetException.Reason.UNAVAILABLE);
            }

            try {
                journal.append(List.of(RecordInput.of(encode(scope, offsets))));
            } catch (LogException exception) {
                throw new OffsetException(exception.reason() == LogException.Reason.STORAGE_FULL
                        ? OffsetException.Reason.STORAGE_FULL : OffsetException.Reason.UNAVAILABLE);
            }

            SortedMap<Integer, Long> updated = apply(new Commit(scope, offsets));

            if (journal.end().position() > Math.max(compactBytes, 2 * baseSize)) {
                compact();
            }

            return updated;

        } finally {
            commitLock.unlock();
        }
    }

    /** The committed offsets of a group for a topic, by partition. */
    public SortedMap<Integer, Long> committed(ResourceName client, ResourceName group, UUID topic) {
        return committed.getOrDefault(new Scope(client, group, topic), Collections.emptySortedMap());
    }

    /** Number of group and topic pairs with committed offsets. */
    public int scopeCount() {
        return committed.size();
    }

    /** Bytes of the journal; 0 when it is not open. */
    public long journalBytes() {
        commitLock.lock();
        try {
            return journal == null ? 0 : journal.end().position();
        } finally {
            commitLock.unlock();
        }
    }

    private record Commit(Scope scope, SortedMap<Integer, Long> offsets) {
    }

    /** Publishes the offsets of a scope as one new unmodifiable map. */
    private SortedMap<Integer, Long> apply(Commit commit) {
        SortedMap<Integer, Long> merged = new TreeMap<>(committed.getOrDefault(commit.scope(),
                Collections.emptySortedMap()));
        merged.putAll(commit.offsets());
        SortedMap<Integer, Long> view = Collections.unmodifiableSortedMap(merged);
        committed.put(commit.scope(), view);
        return view;
    }

    // ========================================================
    // Journal records
    // ========================================================

    static byte[] encode(Scope scope, SortedMap<Integer, Long> offsets) {
        ObjectNode node = JSON.createObjectNode();
        node.put("client", scope.client().value());
        node.put("group", scope.group().value());
        node.put("topic", scope.topic().toString());
        ObjectNode values = node.putObject("offsets");
        offsets.forEach((partition, offset) -> values.put(Integer.toString(partition), offset));
        try {
            return JSON.writeValueAsBytes(node);
        } catch (IOException exception) {
            throw new IllegalStateException("A commit could not be encoded", exception);
        }
    }

    static Commit decode(byte[] value) throws StorageException {

        try {
            JsonNode node = JSON.readTree(value);

            if (node == null || !node.isObject() || node.size() != RECORD_FIELDS.size()) {
                throw invalid();
            }

            for (Iterator<String> names = node.fieldNames(); names.hasNext(); ) {
                if (!RECORD_FIELDS.contains(names.next())) {
                    throw invalid();
                }
            }

            ResourceName client = name(node.get("client"));
            ResourceName group = name(node.get("group"));
            JsonNode topicNode = node.get("topic");

            if (!topicNode.isTextual()) {
                throw invalid();
            }

            UUID topic = UUID.fromString(topicNode.textValue());

            if (!topic.toString().equals(topicNode.textValue())) {
                throw invalid();
            }

            JsonNode values = node.get("offsets");

            if (!values.isObject() || values.isEmpty()) {
                throw invalid();
            }

            SortedMap<Integer, Long> offsets = new TreeMap<>();

            for (Iterator<Map.Entry<String, JsonNode>> fields = values.fields(); fields.hasNext(); ) {
                Map.Entry<String, JsonNode> field = fields.next();
                int partition = Integer.parseInt(field.getKey());
                if (partition < 0 || !Integer.toString(partition).equals(field.getKey())
                        || !field.getValue().isIntegralNumber() || !field.getValue().canConvertToLong()
                        || field.getValue().longValue() < 0) {
                    throw invalid();
                }
                offsets.put(partition, field.getValue().longValue());
            }

            return new Commit(new Scope(client, group, topic), offsets);

        } catch (StorageException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw invalid();
        }
    }

    private static ResourceName name(JsonNode node) throws StorageException {
        if (node == null || !node.isTextual() || !ResourceName.isValid(node.textValue())) {
            throw invalid();
        }
        return new ResourceName(node.textValue());
    }

    private static StorageException invalid() {
        return new StorageException("The consumer-group offsets are not valid");
    }

    // ========================================================
    // Compaction
    // ========================================================

    /**
     * Rewrites the journal with one record per group and topic. The
     * compacted journal is written and forced under a temporary name
     * and renamed over the journal, so a stop at any point leaves
     * either the old or the new journal, both complete.
     */
    private void compact() {

        Path file = directory.resolve(FILE_NAME);
        Path temporary = directory.resolve(COMPACT_FILE_NAME);
        boolean closed = false;

        try {
            Files.deleteIfExists(temporary);
            Files.createFile(temporary, PosixFilePermissions.asFileAttribute(PRIVATE_FILE));

            try (PartitionLog compacted = PartitionLog.open(temporary, COMPACT_FILE_NAME, limits,
                    SyncPolicy.ALWAYS, clock, log)) {

                List<RecordInput> batch = new ArrayList<>();
                int batchBytes = 0;

                for (Map.Entry<Scope, SortedMap<Integer, Long>> entry : snapshotOrder().entrySet()) {
                    byte[] value = encode(entry.getKey(), entry.getValue());
                    if (!batch.isEmpty() && (batch.size() == COMPACT_BATCH_RECORDS
                            || batchBytes + value.length > COMPACT_BATCH_BYTES)) {
                        compacted.append(batch);
                        batch = new ArrayList<>();
                        batchBytes = 0;
                    }
                    batch.add(RecordInput.of(value));
                    batchBytes += value.length;
                }

                if (!batch.isEmpty()) {
                    compacted.append(batch);
                }
            }

            journal.close();
            closed = true;
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            AtomicFiles.forceDirectory(directory);

        } catch (IOException | LogException | RuntimeException exception) {
            log.accept("The consumer-group offsets could not be compacted: " + exception.getClass().getSimpleName());
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // The next start removes it.
            }
            if (!closed) {
                return;
            }
        }

        try {
            journal = PartitionLog.open(file, FILE_NAME, limits, SyncPolicy.ALWAYS, clock, log);
            if (journal.state() != PartitionLog.State.AVAILABLE) {
                journal.close();
                journal = null;
            }
        } catch (IOException | RuntimeException exception) {
            journal = null;
        }

        if (journal == null) {
            log.accept("The consumer-group offsets could not be reopened; commits are refused until restart");
            return;
        }

        baseSize = journal.end().position();
        log.accept("Consumer-group offsets compacted: " + committed.size() + " groups and topics in "
                + baseSize + " bytes");
    }

    /** The scopes in a fixed order, so a compacted journal does not depend on map iteration. */
    private SortedMap<Scope, SortedMap<Integer, Long>> snapshotOrder() {
        SortedMap<Scope, SortedMap<Integer, Long>> ordered = new TreeMap<>((a, b) -> {
            int byClient = a.client().compareTo(b.client());
            if (byClient != 0) {
                return byClient;
            }
            int byGroup = a.group().compareTo(b.group());
            return byGroup != 0 ? byGroup : a.topic().compareTo(b.topic());
        });
        ordered.putAll(committed);
        return ordered;
    }

    @Override
    public void close() {
        commitLock.lock();
        try {
            if (journal != null) {
                journal.close();
                journal = null;
            }
        } finally {
            commitLock.unlock();
        }
    }
}
