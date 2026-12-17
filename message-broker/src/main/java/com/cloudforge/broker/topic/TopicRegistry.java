package com.cloudforge.broker.topic;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.AtomicFiles;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The topics of the broker, kept in topics.json in the data
 * directory with one directory per topic below topics/.
 *
 * <p>A topic is created in this order: its directory, one directory
 * per partition and an empty log file in each are created and made
 * durable, then the new metadata replaces topics.json atomically,
 * and only then does the topic become visible. A crash in between
 * leaves a directory that no metadata names and that holds no
 * record; the next start removes it. A directory that no metadata
 * names but that holds anything else is never removed: the broker
 * refuses to start.
 *
 * <p>Creation is serialized; lookups read an immutable snapshot and
 * take no lock. A metadata write that fails leaves the durable state
 * uncertain, so topic creation stays disabled until the broker
 * restarts and reads the metadata again; lookups continue with the
 * topics known before the failure.
 */
public final class TopicRegistry {

    public static final String METADATA_FILE = "topics.json";
    public static final String TOPICS_DIRECTORY = "topics";

    /** Name of the record log in the directory of each partition. */
    public static final String PARTITION_LOG_FILE = "partition.log";

    static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
            Set.copyOf(PosixFilePermissions.fromString("rwx------"));

    static final Set<PosixFilePermission> PRIVATE_FILE =
            Set.copyOf(PosixFilePermissions.fromString("rw-------"));

    private static final Pattern PARTITION = Pattern.compile("0|[1-9][0-9]{0,2}");

    /** File operations of a topic creation; replaced in tests to inject failures. */
    interface TopicFiles {

        /**
         * Creates the private directory of a topic with a private
         * directory and an empty log file per partition, and makes
         * them durable.
         */
        void createTopic(Path directory, int partitions) throws IOException;

        /** Replaces a file atomically and durably. */
        void replace(Path target, byte[] content) throws IOException;
    }

    static final TopicFiles DURABLE_FILES = new TopicFiles() {

        @Override
        public void createTopic(Path directory, int partitions) throws IOException {
            Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY));
            completePartitions(directory, partitions);
            AtomicFiles.forceDirectory(directory.getParent());
        }

        @Override
        public void replace(Path target, byte[] content) throws IOException {
            AtomicFiles.write(target, content);
        }
    };

    /** An immutable view of the topics. */
    private record Snapshot(Map<ResourceName, Topic> byName, int totalPartitions) {

        static final Snapshot EMPTY = new Snapshot(Map.of(), 0);

        static Snapshot of(List<Topic> topics) {
            Map<ResourceName, Topic> byName = new TreeMap<>();
            int total = 0;
            for (Topic topic : topics) {
                byName.put(topic.name(), topic);
                total += topic.partitions();
            }
            return new Snapshot(Collections.unmodifiableMap(byName), total);
        }

        Snapshot with(Topic topic) {
            List<Topic> topics = new ArrayList<>(byName.values());
            topics.add(topic);
            return of(topics);
        }
    }

    /** The outcome of a create request. */
    public record Creation(Topic topic, boolean created) {
    }

    private final Path metadataFile;
    private final Path topicsDirectory;
    private final BrokerLimits limits;
    private final Set<ResourceName> clients;
    private final Clock clock;
    private final Supplier<UUID> ids;
    private final TopicFiles files;
    private final Consumer<String> log;

    private final Object creationLock = new Object();

    private volatile Snapshot snapshot;

    /** Guarded by creationLock. */
    private boolean creationDisabled;

    private TopicRegistry(Path dataDirectory, BrokerLimits limits, Set<ResourceName> clients, Clock clock,
                          Supplier<UUID> ids, TopicFiles files, Consumer<String> log, Snapshot snapshot) {
        this.metadataFile = dataDirectory.resolve(METADATA_FILE);
        this.topicsDirectory = dataDirectory.resolve(TOPICS_DIRECTORY);
        this.limits = limits;
        this.clients = Set.copyOf(clients);
        this.clock = clock;
        this.ids = ids;
        this.files = files;
        this.log = log;
        this.snapshot = snapshot;
    }

    /**
     * Reads the topics of locked broker storage, removes the empty
     * directory a crashed creation left behind and checks that every
     * topic has its directory.
     *
     * @param clients the configured client identifiers; a topic can be
     *                created for these owners only
     */
    public static TopicRegistry open(StorageRoot storage, BrokerLimits limits, Set<ResourceName> clients,
                                     Clock clock, Consumer<String> log) throws StorageException {

        Objects.requireNonNull(storage, "Storage is required");

        if (!storage.isHeld()) {
            throw new StorageException("The data directory is not locked");
        }

        return open(storage.directory(), limits, clients, clock, UUID::randomUUID, DURABLE_FILES, log);
    }

    static TopicRegistry open(Path dataDirectory, BrokerLimits limits, Set<ResourceName> clients, Clock clock,
                              Supplier<UUID> ids, TopicFiles files, Consumer<String> log)
            throws StorageException {

        Objects.requireNonNull(dataDirectory, "Data directory is required");
        Objects.requireNonNull(limits, "Limits are required");
        Objects.requireNonNull(clients, "Clients are required");
        Objects.requireNonNull(clock, "Clock is required");
        Objects.requireNonNull(ids, "Identifier source is required");
        Objects.requireNonNull(files, "Topic files are required");
        Objects.requireNonNull(log, "Log is required");

        try {
            UserPrincipal user = Files.getOwner(dataDirectory, LinkOption.NOFOLLOW_LINKS);
            Path topicsDirectory = dataDirectory.resolve(TOPICS_DIRECTORY);
            Path metadataFile = dataDirectory.resolve(METADATA_FILE);

            prepareTopicsDirectory(topicsDirectory, user);

            // The temporary file of an interrupted metadata write.
            Files.deleteIfExists(dataDirectory.resolve(METADATA_FILE + AtomicFiles.TEMPORARY_SUFFIX));

            List<Topic> topics = readMetadata(metadataFile, user);

            reconcileDirectories(topicsDirectory, topics, user, log);

            return new TopicRegistry(dataDirectory, limits, clients, clock, ids, files, log,
                    topics.isEmpty() ? Snapshot.EMPTY : Snapshot.of(topics));

        } catch (StorageException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new StorageException("The topic metadata could not be read");
        }
    }

    // ========================================================
    // Creation
    // ========================================================

    /**
     * Creates a topic, or returns the existing topic of the same name
     * when it has the same partition count and owner.
     */
    public Creation create(ResourceName name, int partitions, ResourceName owner) throws TopicException {

        Objects.requireNonNull(name, "Topic name is required");
        Objects.requireNonNull(owner, "Topic owner is required");

        if (partitions < 1 || partitions > limits.maxPartitionsPerTopic()) {
            throw new TopicException(TopicException.Reason.INVALID_PARTITION_COUNT);
        }

        if (!clients.contains(owner)) {
            throw new TopicException(TopicException.Reason.UNKNOWN_OWNER);
        }

        synchronized (creationLock) {

            Snapshot current = snapshot;
            Topic existing = current.byName().get(name);

            if (existing != null) {
                if (existing.hasSettings(partitions, owner)) {
                    return new Creation(existing, false);
                }
                throw new TopicException(TopicException.Reason.TOPIC_EXISTS);
            }

            if (creationDisabled) {
                throw new TopicException(TopicException.Reason.CREATION_DISABLED);
            }

            if (current.byName().size() >= limits.maxTopics()
                    || current.totalPartitions() + partitions > limits.maxTotalPartitions()) {
                throw new TopicException(TopicException.Reason.QUOTA_EXCEEDED);
            }

            Topic topic = new Topic(newId(current), name, partitions, owner,
                    clock.instant().truncatedTo(ChronoUnit.MILLIS));
            Path directory = topicsDirectory.resolve(topic.id().toString());

            try {
                files.createTopic(directory, partitions);
            } catch (IOException | RuntimeException exception) {
                removeUnfinishedTopic(directory);
                log.accept("Topic directory could not be created: " + exception.getClass().getSimpleName());
                throw new TopicException(TopicException.Reason.STORAGE_FAILED);
            }

            Snapshot next = current.with(topic);

            try {
                files.replace(metadataFile, TopicMetadata.write(next.byName().values()));
            } catch (IOException | RuntimeException exception) {
                // The new metadata may or may not be durable. The
                // directory stays: a restart either finds the topic
                // with its directory or removes the unfinished one.
                creationDisabled = true;
                log.accept("Topic metadata could not be written: " + exception.getClass().getSimpleName()
                        + "; topic creation is disabled until restart");
                throw new TopicException(TopicException.Reason.STORAGE_FAILED);
            }

            snapshot = next;
            log.accept("Topic created: " + name + " with " + partitions + " partitions for " + owner);

            return new Creation(topic, true);
        }
    }

    private UUID newId(Snapshot current) {

        Set<UUID> used = new HashSet<>();
        current.byName().values().forEach(topic -> used.add(topic.id()));

        while (true) {
            UUID id = ids.get();
            if (!used.contains(id) && !Files.exists(topicsDirectory.resolve(id.toString()), LinkOption.NOFOLLOW_LINKS)) {
                return id;
            }
        }
    }

    private static void removeUnfinishedTopic(Path directory) {
        try {
            if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) && isUnfinishedTopic(directory)) {
                deleteUnfinishedTopic(directory);
                AtomicFiles.forceDirectory(directory.getParent());
            }
        } catch (IOException | RuntimeException ignored) {
            // The next start removes the directory of an unfinished creation.
        }
    }


    // ========================================================
    // Lookup
    // ========================================================

    /** The topics the principal may see, sorted by name. */
    public List<Topic> list(Principal principal) {

        Objects.requireNonNull(principal, "Principal is required");

        return snapshot.byName().values().stream()
                .filter(topic -> topic.isVisibleTo(principal))
                .toList();
    }

    /**
     * The topic of the name. A topic of another client is answered
     * like a missing topic, so a client learns nothing about it.
     */
    public Topic require(Principal principal, ResourceName name) throws TopicException {

        Objects.requireNonNull(principal, "Principal is required");
        Objects.requireNonNull(name, "Topic name is required");

        Topic topic = snapshot.byName().get(name);

        if (topic == null || !topic.isVisibleTo(principal)) {
            throw new TopicException(TopicException.Reason.TOPIC_NOT_FOUND);
        }

        return topic;
    }

    /**
     * The partition of a path segment: a whole number without sign or
     * leading zeros that is lower than the partition count.
     */
    public static int requirePartition(Topic topic, String text) throws TopicException {

        Objects.requireNonNull(topic, "Topic is required");

        if (text == null || !PARTITION.matcher(text).matches()) {
            throw new TopicException(TopicException.Reason.INVALID_PARTITION);
        }

        int partition = Integer.parseInt(text);

        if (partition >= topic.partitions()) {
            throw new TopicException(TopicException.Reason.PARTITION_NOT_FOUND);
        }

        return partition;
    }

    /** The directory of a topic. */
    public Path directory(Topic topic) {
        return topicsDirectory.resolve(topic.id().toString());
    }

    /** The log file of a partition of a topic, named after internal identifiers only. */
    public Path partitionLogFile(Topic topic, int partition) {

        if (partition < 0 || partition >= topic.partitions()) {
            throw new IllegalArgumentException("The partition is not part of the topic");
        }

        return directory(topic).resolve(Integer.toString(partition)).resolve(PARTITION_LOG_FILE);
    }

    /** Number of topics. */
    public int topicCount() {
        return snapshot.byName().size();
    }

    /** Number of partitions of all topics. */
    public int totalPartitions() {
        return snapshot.totalPartitions();
    }

    /** Number of topics whose owner is not a configured client. */
    public long topicsWithoutConfiguredOwner() {
        return snapshot.byName().values().stream()
                .filter(topic -> !clients.contains(topic.owner()))
                .count();
    }

    /** Whether a failed metadata write disabled topic creation. */
    public boolean isCreationDisabled() {
        synchronized (creationLock) {
            return creationDisabled;
        }
    }

    // ========================================================
    // Startup
    // ========================================================

    private static void prepareTopicsDirectory(Path directory, UserPrincipal user) throws IOException {

        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY));
            AtomicFiles.forceDirectory(directory.getParent());
        }

        if (!isPrivateDirectory(directory, user)) {
            throw new StorageException(
                    "The topics directory must be a directory of the broker user with the permissions rwx------");
        }
    }

    private static List<Topic> readMetadata(Path file, UserPrincipal user) throws IOException {

        PosixFileAttributes attributes;

        try {
            attributes = Files.readAttributes(file, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return List.of();
        }

        if (!attributes.isRegularFile() || !attributes.owner().equals(user)) {
            throw new StorageException("The topic metadata must be a regular file of the broker user");
        }

        if (attributes.size() > TopicMetadata.MAX_BYTES) {
            throw new StorageException("The topic metadata is not valid");
        }

        byte[] content;

        try (InputStream input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            content = input.readNBytes(TopicMetadata.MAX_BYTES + 1);
        }

        return TopicMetadata.read(content);
    }

    /**
     * Removes directories of unfinished creations that no topic names,
     * and refuses storage in which a topic or partition directory is
     * missing or in which topics/ holds anything else.
     */
    private static void reconcileDirectories(Path topicsDirectory, List<Topic> topics, UserPrincipal user,
                                             Consumer<String> log) throws IOException {

        Set<String> expected = new HashSet<>();
        topics.forEach(topic -> expected.add(topic.id().toString()));

        List<Path> orphans = new ArrayList<>();

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(topicsDirectory)) {
            for (Path entry : entries) {

                String name = entry.getFileName().toString();

                if (!isCanonicalId(name) || !isPrivateDirectory(entry, user)) {
                    throw new StorageException("The topics directory holds an entry that is not a topic directory");
                }

                if (!expected.remove(name)) {
                    orphans.add(entry);
                }
            }
        }

        if (!expected.isEmpty()) {
            throw new StorageException("A topic directory is missing");
        }

        for (Path orphan : orphans) {
            if (!isUnfinishedTopic(orphan)) {
                throw new StorageException("A topic directory without metadata holds data");
            }
        }

        List<Topic> incomplete = new ArrayList<>();

        for (Topic topic : topics) {
            if (!hasAllPartitions(topicsDirectory.resolve(topic.id().toString()), topic, user)) {
                incomplete.add(topic);
            }
        }

        // Every directory is checked before any is changed.
        for (Topic topic : incomplete) {
            completePartitions(topicsDirectory.resolve(topic.id().toString()), topic.partitions());
        }

        for (Path orphan : orphans) {
            deleteUnfinishedTopic(orphan);
        }

        if (!orphans.isEmpty()) {
            AtomicFiles.forceDirectory(topicsDirectory);
            log.accept("Removed " + orphans.size() + " topic directories of an unfinished creation");
        }

        if (!incomplete.isEmpty()) {
            log.accept("Created the missing partition logs of " + incomplete.size() + " topics");
        }
    }

    /**
     * Checks the directory of a stored topic: every entry must be a
     * private directory of a partition of the topic that holds nothing
     * or a private log file. Returns whether every partition has its
     * log. A topic may lack partition logs only while none of its logs
     * holds data: a topic stored before partition logs existed, or
     * one whose upgrade stopped part way.
     */
    private static boolean hasAllPartitions(Path directory, Topic topic, UserPrincipal user) throws IOException {

        int logs = 0;
        boolean data = false;

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {

                String name = entry.getFileName().toString();

                if (!PARTITION.matcher(name).matches()
                        || Integer.parseInt(name) >= topic.partitions()
                        || !isPrivateDirectory(entry, user)) {
                    throw new StorageException("A partition directory of a topic is not valid");
                }

                Optional<PosixFileAttributes> file = partitionLog(entry, user);

                if (file.isPresent()) {
                    logs++;
                    data |= file.get().size() > 0;
                }
            }
        }

        if (logs == topic.partitions()) {
            return true;
        }

        if (data) {
            throw new StorageException("A partition log of a topic is missing");
        }

        return false;
    }

    /** The attributes of the private log file of a partition directory, if it has one. */
    private static Optional<PosixFileAttributes> partitionLog(Path partitionDirectory, UserPrincipal user)
            throws IOException {

        PosixFileAttributes found = null;

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(partitionDirectory)) {
            for (Path entry : entries) {

                if (!PARTITION_LOG_FILE.equals(entry.getFileName().toString())) {
                    throw new StorageException("A partition directory of a topic is not valid");
                }

                found = Files.readAttributes(entry, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);

                if (!found.isRegularFile() || !found.owner().equals(user)
                        || !found.permissions().equals(PRIVATE_FILE)) {
                    throw new StorageException("A partition log of a topic is not valid");
                }
            }
        }

        return Optional.ofNullable(found);
    }

    /** Creates the partition directories and empty log files a topic directory lacks. */
    static void completePartitions(Path directory, int partitions) throws IOException {

        for (int partition = 0; partition < partitions; partition++) {

            Path partitionDirectory = directory.resolve(Integer.toString(partition));

            if (!Files.exists(partitionDirectory, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectory(partitionDirectory, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY));
            }

            Path file = partitionDirectory.resolve(PARTITION_LOG_FILE);

            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                Files.createFile(file, PosixFilePermissions.asFileAttribute(PRIVATE_FILE));
            }

            AtomicFiles.forceDirectory(partitionDirectory);
        }

        AtomicFiles.forceDirectory(directory);
    }

    /**
     * Whether a directory holds nothing but partition directories that
     * are empty or hold an empty log file, as a creation leaves them
     * before its metadata is written.
     */
    private static boolean isUnfinishedTopic(Path directory) throws IOException {

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {

                if (!PARTITION.matcher(entry.getFileName().toString()).matches()
                        || !Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    return false;
                }

                try (DirectoryStream<Path> files = Files.newDirectoryStream(entry)) {
                    for (Path file : files) {
                        PosixFileAttributes attributes =
                                Files.readAttributes(file, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                        if (!PARTITION_LOG_FILE.equals(file.getFileName().toString())
                                || !attributes.isRegularFile() || attributes.size() != 0) {
                            return false;
                        }
                    }
                }
            }
        }

        return true;
    }

    private static void deleteUnfinishedTopic(Path directory) throws IOException {

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                Files.deleteIfExists(entry.resolve(PARTITION_LOG_FILE));
                Files.delete(entry);
            }
        }

        Files.delete(directory);
    }

    private static boolean isCanonicalId(String name) {
        try {
            return TopicMetadata.canonicalId(name).toString().equals(name);
        } catch (StorageException exception) {
            return false;
        }
    }

    private static boolean isPrivateDirectory(Path directory, UserPrincipal user) throws IOException {

        PosixFileAttributes attributes =
                Files.readAttributes(directory, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);

        return attributes.isDirectory()
                && attributes.owner().equals(user)
                && attributes.permissions().equals(PRIVATE_DIRECTORY);
    }

    /** The topic of the name, whatever the principal; for logging and tests. */
    Optional<Topic> find(ResourceName name) {
        return Optional.ofNullable(snapshot.byName().get(name));
    }
}
