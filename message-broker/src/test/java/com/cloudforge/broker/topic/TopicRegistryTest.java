package com.cloudforge.broker.topic;

import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicRegistryTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T10:00:00.123456Z"), ZoneOffset.UTC);

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");
    private static final ResourceName INVOICES = new ResourceName("invoices");
    private static final ResourceName PAYMENTS = new ResourceName("payments");

    private static final Principal.Client BILLING_CLIENT = new Principal.Client(BILLING);
    private static final Principal.Client SHIPPING_CLIENT = new Principal.Client(SHIPPING);

    private static final Set<ResourceName> CLIENTS = Set.of(BILLING, SHIPPING);

    @TempDir
    Path temporary;

    private StorageRoot storage;

    private final List<String> logs = new CopyOnWriteArrayList<>();

    @BeforeEach
    void lock() throws StorageException {
        storage = StorageRoot.open(data());
    }

    @AfterEach
    void release() {
        storage.close();
    }

    private Path data() {
        return temporary.resolve("data");
    }

    private Path topics() {
        return data().resolve(TopicRegistry.TOPICS_DIRECTORY);
    }

    private Path metadata() {
        return data().resolve(TopicRegistry.METADATA_FILE);
    }

    private static BrokerLimits limits(int perTopic, int topics, int total) {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                perTopic, topics, total, d.maxPartitionBytes(), d.minFreeDiskBytes(),
                d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    private TopicRegistry open() throws StorageException {
        return open(BrokerLimits.DEFAULTS);
    }

    private TopicRegistry open(BrokerLimits limits) throws StorageException {
        return TopicRegistry.open(storage, limits, CLIENTS, CLOCK, logs::add);
    }

    private TopicRegistry open(TopicRegistry.TopicFiles files) throws StorageException {
        return TopicRegistry.open(data(), BrokerLimits.DEFAULTS, CLIENTS, CLOCK, UUID::randomUUID, files, logs::add);
    }

    private static List<String> entries(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    private static String permissions(Path path) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS));
    }

    private static TopicException.Reason refused(Callable<?> action) {
        return assertThrows(TopicException.class, action::call).reason();
    }

    private String failure() {
        return assertThrows(StorageException.class, this::open).getMessage();
    }

    // ========================================================
    // Creation
    // ========================================================

    @Test
    void shouldStartEmptyWithAPrivateTopicsDirectory() throws Exception {

        TopicRegistry registry = open();

        assertEquals(0, registry.topicCount());
        assertEquals(0, registry.totalPartitions());
        assertEquals(List.of(), registry.list(Principal.ADMIN));
        assertEquals("rwx------", permissions(topics()));
        assertEquals(List.of(), entries(topics()));
        assertFalse(Files.exists(metadata()), "Nothing is written before the first topic");
    }

    @Test
    void shouldCreateATopicWithItsDirectoryAndMetadata() throws Exception {

        TopicRegistry registry = open();

        TopicRegistry.Creation creation = registry.create(INVOICES, 4, BILLING);
        Topic topic = creation.topic();

        assertTrue(creation.created());
        assertEquals(INVOICES, topic.name());
        assertEquals(4, topic.partitions());
        assertEquals(BILLING, topic.owner());
        assertEquals(Instant.parse("2026-12-17T10:00:00.123Z"), topic.createdAt());

        assertEquals(List.of(topic.id().toString()), entries(topics()));
        assertEquals(registry.directory(topic), topics().resolve(topic.id().toString()));
        assertEquals("rwx------", permissions(registry.directory(topic)));
        assertEquals("rw-------", permissions(metadata()));
        assertEquals(List.of(topic), TopicMetadata.read(Files.readAllBytes(metadata())));
        assertFalse(Files.exists(data().resolve("topics.json.tmp")));

        assertEquals(1, registry.topicCount());
        assertEquals(4, registry.totalPartitions());
        assertTrue(logs.contains("Topic created: invoices with 4 partitions for billing"), logs.toString());
    }

    @Test
    void shouldReturnTheExistingTopicForTheSameSettings() throws Exception {

        TopicRegistry registry = open();
        Topic first = registry.create(INVOICES, 4, BILLING).topic();
        byte[] stored = Files.readAllBytes(metadata());

        TopicRegistry.Creation again = registry.create(INVOICES, 4, BILLING);

        assertFalse(again.created());
        assertSame(first, again.topic());
        assertArrayEquals(stored, Files.readAllBytes(metadata()));
        assertEquals(1, entries(topics()).size());
    }

    @Test
    void shouldRefuseTheSameNameWithOtherSettings() throws Exception {

        TopicRegistry registry = open();
        registry.create(INVOICES, 4, BILLING);
        byte[] stored = Files.readAllBytes(metadata());

        assertEquals(TopicException.Reason.TOPIC_EXISTS, refused(() -> registry.create(INVOICES, 8, BILLING)));
        assertEquals(TopicException.Reason.TOPIC_EXISTS, refused(() -> registry.create(INVOICES, 4, SHIPPING)));

        assertArrayEquals(stored, Files.readAllBytes(metadata()));
        assertEquals(4, registry.require(Principal.ADMIN, INVOICES).partitions());
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 33, 256, Integer.MAX_VALUE})
    void shouldRefuseAPartitionCountOutsideTheLimit(int partitions) throws Exception {

        TopicRegistry registry = open();

        assertEquals(TopicException.Reason.INVALID_PARTITION_COUNT,
                refused(() -> registry.create(INVOICES, partitions, BILLING)));
        assertEquals(List.of(), entries(topics()));
    }

    @Test
    void shouldAcceptTheBoundaryPartitionCounts() throws Exception {

        TopicRegistry registry = open();

        assertEquals(1, registry.create(INVOICES, 1, BILLING).topic().partitions());
        assertEquals(32, registry.create(PAYMENTS, 32, BILLING).topic().partitions());
    }

    @Test
    void shouldRefuseAnOwnerThatIsNotAConfiguredClient() throws Exception {

        TopicRegistry registry = open();

        assertEquals(TopicException.Reason.UNKNOWN_OWNER,
                refused(() -> registry.create(INVOICES, 4, new ResourceName("unknown"))));
        assertEquals(List.of(), entries(topics()));
    }

    @Test
    void shouldEnforceTheTopicQuota() throws Exception {

        TopicRegistry registry = open(limits(4, 2, 100));
        registry.create(INVOICES, 1, BILLING);
        registry.create(PAYMENTS, 1, BILLING);

        assertEquals(TopicException.Reason.QUOTA_EXCEEDED,
                refused(() -> registry.create(new ResourceName("refunds"), 1, BILLING)));

        // A repeated create of an existing topic is still answered.
        assertFalse(registry.create(INVOICES, 1, BILLING).created());
        assertEquals(2, entries(topics()).size());
    }

    @Test
    void shouldEnforceTheTotalPartitionQuota() throws Exception {

        TopicRegistry registry = open(limits(8, 10, 10));
        registry.create(INVOICES, 8, BILLING);

        assertEquals(TopicException.Reason.QUOTA_EXCEEDED, refused(() -> registry.create(PAYMENTS, 3, BILLING)));
        assertEquals(2, registry.create(PAYMENTS, 2, BILLING).topic().partitions());
        assertEquals(10, registry.totalPartitions());
    }

    @Test
    void shouldGiveEveryTopicItsOwnIdentifier() throws Exception {

        TopicRegistry registry = open();
        Topic first = registry.create(INVOICES, 1, BILLING).topic();
        Topic second = registry.create(PAYMENTS, 1, BILLING).topic();

        assertNotEquals(first.id(), second.id());
        assertEquals(2, entries(topics()).size());
    }

    @Test
    void shouldSkipAnIdentifierThatIsAlreadyUsed() throws Exception {

        UUID taken = UUID.fromString("6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10");
        UUID free = UUID.fromString("0b7e4f2c-1a3d-4e5f-8a9b-2c3d4e5f6a7b");
        List<UUID> sequence = new ArrayList<>(List.of(taken, taken, free));

        TopicRegistry registry = TopicRegistry.open(data(), BrokerLimits.DEFAULTS, CLIENTS, CLOCK,
                () -> sequence.remove(0), TopicRegistry.DURABLE_FILES, logs::add);

        assertEquals(taken, registry.create(INVOICES, 1, BILLING).topic().id());
        assertEquals(free, registry.create(PAYMENTS, 1, BILLING).topic().id());
    }

    // ========================================================
    // Lookup and isolation
    // ========================================================

    @Test
    void shouldListAllTopicsForTheAdministratorAndOwnTopicsForAClient() throws Exception {

        TopicRegistry registry = open();
        Topic payments = registry.create(PAYMENTS, 2, BILLING).topic();
        Topic invoices = registry.create(INVOICES, 1, BILLING).topic();
        Topic parcels = registry.create(new ResourceName("parcels"), 1, SHIPPING).topic();

        assertEquals(List.of(invoices, parcels, payments), registry.list(Principal.ADMIN));
        assertEquals(List.of(invoices, payments), registry.list(BILLING_CLIENT));
        assertEquals(List.of(parcels), registry.list(SHIPPING_CLIENT));
        assertEquals(List.of(), registry.list(new Principal.Client(new ResourceName("audit"))));
    }

    @Test
    void shouldAnswerTheTopicOfAnotherClientLikeAMissingTopic() throws Exception {

        TopicRegistry registry = open();
        Topic invoices = registry.create(INVOICES, 1, BILLING).topic();

        assertEquals(invoices, registry.require(Principal.ADMIN, INVOICES));
        assertEquals(invoices, registry.require(BILLING_CLIENT, INVOICES));
        assertEquals(TopicException.Reason.TOPIC_NOT_FOUND,
                refused(() -> registry.require(SHIPPING_CLIENT, INVOICES)));
        assertEquals(TopicException.Reason.TOPIC_NOT_FOUND,
                refused(() -> registry.require(BILLING_CLIENT, PAYMENTS)));
        assertEquals(TopicException.Reason.TOPIC_NOT_FOUND,
                refused(() -> registry.require(Principal.ADMIN, PAYMENTS)));
    }

    @Test
    void shouldResolvePartitionsOfATopic() throws Exception {

        Topic topic = open().create(INVOICES, 12, BILLING).topic();

        assertEquals(0, TopicRegistry.requirePartition(topic, "0"));
        assertEquals(11, TopicRegistry.requirePartition(topic, "11"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"12", "13", "999"})
    void shouldAnswerAMissingPartition(String partition) throws Exception {

        Topic topic = open().create(INVOICES, 12, BILLING).topic();

        assertEquals(TopicException.Reason.PARTITION_NOT_FOUND,
                refused(() -> TopicRegistry.requirePartition(topic, partition)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-1", "+1", "01", "00", "1.0", "1e1", "a", " 1", "1000", "2147483648",
            "99999999999999999999", "١"})
    void shouldRejectAPartitionThatIsNotAPlainNumber(String partition) throws Exception {

        Topic topic = open().create(INVOICES, 12, BILLING).topic();

        assertEquals(TopicException.Reason.INVALID_PARTITION,
                refused(() -> TopicRegistry.requirePartition(topic, partition)));
        assertEquals(TopicException.Reason.INVALID_PARTITION,
                refused(() -> TopicRegistry.requirePartition(topic, null)));
    }

    // ========================================================
    // Restart
    // ========================================================

    @Test
    void shouldReadTheSameTopicsAfterARestart() throws Exception {

        TopicRegistry first = open(limits(8, 10, 18));
        Topic invoices = first.create(INVOICES, 4, BILLING).topic();
        Topic payments = first.create(PAYMENTS, 8, SHIPPING).topic();

        storage.close();
        storage = StorageRoot.open(data());

        TopicRegistry second = open(limits(8, 10, 18));

        assertEquals(List.of(invoices, payments), second.list(Principal.ADMIN));
        assertEquals(12, second.totalPartitions());
        assertFalse(second.create(INVOICES, 4, BILLING).created());
        assertEquals(TopicException.Reason.TOPIC_EXISTS, refused(() -> second.create(PAYMENTS, 4, SHIPPING)));
        assertEquals(TopicException.Reason.QUOTA_EXCEEDED,
                refused(() -> second.create(new ResourceName("refunds"), 8, BILLING)));
    }

    @Test
    void shouldKeepTopicsOfClientsThatAreNoLongerConfigured() throws Exception {

        open().create(INVOICES, 4, SHIPPING);

        TopicRegistry restarted = TopicRegistry.open(storage, BrokerLimits.DEFAULTS, Set.of(BILLING), CLOCK, logs::add);

        assertEquals(1, restarted.topicCount());
        assertEquals(1, restarted.topicsWithoutConfiguredOwner());
        assertEquals(TopicException.Reason.UNKNOWN_OWNER,
                refused(() -> restarted.create(PAYMENTS, 1, SHIPPING)));
    }

    @Test
    void shouldKeepTopicsBeyondLowerLimitsButCreateNoMore() throws Exception {

        open().create(INVOICES, 32, BILLING);

        TopicRegistry restarted = open(limits(4, 1, 4));

        assertEquals(32, restarted.require(Principal.ADMIN, INVOICES).partitions());
        assertEquals(32, restarted.totalPartitions());

        // Requests are checked against the limits in force.
        assertEquals(TopicException.Reason.INVALID_PARTITION_COUNT,
                refused(() -> restarted.create(INVOICES, 32, BILLING)));
        assertEquals(TopicException.Reason.TOPIC_EXISTS, refused(() -> restarted.create(INVOICES, 4, BILLING)));
        assertEquals(TopicException.Reason.QUOTA_EXCEEDED, refused(() -> restarted.create(PAYMENTS, 1, BILLING)));
    }

    @Test
    void shouldRemoveTheEmptyDirectoryOfAnUnfinishedCreation() throws Exception {

        Topic kept = open().create(INVOICES, 1, BILLING).topic();
        Path orphan = topics().resolve(UUID.randomUUID().toString());
        Files.createDirectory(orphan, PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));

        TopicRegistry restarted = open();

        assertEquals(List.of(kept.id().toString()), entries(topics()));
        assertEquals(1, restarted.topicCount());
        assertTrue(logs.contains("Removed 1 topic directories of an unfinished creation"), logs.toString());
    }

    @Test
    void shouldRemoveALeftoverTemporaryMetadataFile() throws Exception {

        open().create(INVOICES, 1, BILLING);
        byte[] stored = Files.readAllBytes(metadata());
        Path temporaryFile = data().resolve("topics.json.tmp");
        Files.write(temporaryFile, "{\"version\":1,\"top".getBytes(StandardCharsets.UTF_8));

        TopicRegistry restarted = open();

        assertFalse(Files.exists(temporaryFile));
        assertArrayEquals(stored, Files.readAllBytes(metadata()));
        assertEquals(1, restarted.topicCount());
    }

    @Test
    void shouldRemoveTheUnfinishedPartitionsOfACreation() throws Exception {

        Topic kept = open().create(INVOICES, 1, BILLING).topic();
        Path orphan = topics().resolve(UUID.randomUUID().toString());
        Files.createDirectory(orphan, PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
        TopicRegistry.completePartitions(orphan, 3);
        Files.delete(orphan.resolve("2").resolve(TopicRegistry.PARTITION_LOG_FILE));

        TopicRegistry restarted = open();

        assertEquals(List.of(kept.id().toString()), entries(topics()));
        assertEquals(1, restarted.topicCount());
        assertTrue(logs.contains("Removed 1 topic directories of an unfinished creation"), logs.toString());
    }

    @Test
    void shouldRefuseAnUnfinishedCreationWhosePartitionLogHoldsData() throws Exception {

        open();
        Path orphan = topics().resolve(UUID.randomUUID().toString());
        Files.createDirectory(orphan, PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
        TopicRegistry.completePartitions(orphan, 2);
        Path log = Files.write(orphan.resolve("1").resolve(TopicRegistry.PARTITION_LOG_FILE), new byte[] {7});

        assertEquals("A topic directory without metadata holds data", failure());
        assertArrayEquals(new byte[] {7}, Files.readAllBytes(log));
        assertEquals(List.of("0", "1"), entries(orphan));
    }

    @Test
    void shouldRefuseADirectoryWithoutMetadataThatHoldsData() throws Exception {

        open();
        Path orphan = topics().resolve(UUID.randomUUID().toString());
        Files.createDirectory(orphan, PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
        Path log = Files.write(orphan.resolve("0.log"), new byte[] {1, 2, 3});

        assertEquals("A topic directory without metadata holds data", failure());
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(log));
    }

    @Test
    void shouldCreateAPrivateDirectoryAndEmptyLogForEveryPartition() throws Exception {

        TopicRegistry registry = open();
        Topic topic = registry.create(INVOICES, 3, BILLING).topic();
        Path directory = registry.directory(topic);

        assertEquals(List.of("0", "1", "2"), entries(directory));

        for (int partition = 0; partition < 3; partition++) {
            Path file = registry.partitionLogFile(topic, partition);
            assertEquals(directory.resolve(Integer.toString(partition)).resolve("partition.log"), file);
            assertEquals(List.of("partition.log"), entries(file.getParent()));
            assertEquals("rwx------", permissions(file.getParent()));
            assertEquals("rw-------", permissions(file));
            assertEquals(0, Files.size(file));
        }

        assertThrows(IllegalArgumentException.class, () -> registry.partitionLogFile(topic, 3));
        assertThrows(IllegalArgumentException.class, () -> registry.partitionLogFile(topic, -1));
    }

    @Test
    void shouldCreateThePartitionsOfATopicStoredWithoutThem() throws Exception {

        Topic topic = open().create(INVOICES, 2, BILLING).topic();
        Path directory = topics().resolve(topic.id().toString());
        deletePartitions(directory);

        TopicRegistry restarted = open();

        assertEquals(List.of("0", "1"), entries(directory));
        assertEquals(0, Files.size(restarted.partitionLogFile(topic, 1)));
        assertEquals("rw-------", permissions(restarted.partitionLogFile(topic, 1)));
        assertTrue(logs.contains("Created the missing partition logs of 1 topics"), logs.toString());

        logs.clear();
        open();
        assertFalse(logs.stream().anyMatch(line -> line.startsWith("Created the missing")), logs.toString());
    }

    @Test
    void shouldCompleteThePartitionsOfAnUpgradeThatStoppedPartWay() throws Exception {

        Topic topic = open().create(INVOICES, 4, BILLING).topic();
        Path directory = topics().resolve(topic.id().toString());
        Files.delete(directory.resolve("3").resolve(TopicRegistry.PARTITION_LOG_FILE));
        Files.delete(directory.resolve("3"));
        Files.delete(directory.resolve("2").resolve(TopicRegistry.PARTITION_LOG_FILE));

        open();

        assertEquals(List.of("0", "1", "2", "3"), entries(directory));
        assertTrue(Files.isRegularFile(directory.resolve("2").resolve(TopicRegistry.PARTITION_LOG_FILE)));
        assertTrue(Files.isRegularFile(directory.resolve("3").resolve(TopicRegistry.PARTITION_LOG_FILE)));
    }

    @Test
    void shouldRefuseAMissingPartitionLogOfATopicWithData() throws Exception {

        Topic topic = open().create(INVOICES, 2, BILLING).topic();
        Path directory = topics().resolve(topic.id().toString());
        Path kept = Files.write(directory.resolve("0").resolve(TopicRegistry.PARTITION_LOG_FILE), new byte[] {1});
        Files.delete(directory.resolve("1").resolve(TopicRegistry.PARTITION_LOG_FILE));

        assertEquals("A partition log of a topic is missing", failure());
        assertEquals(List.of(), entries(directory.resolve("1")));
        assertArrayEquals(new byte[] {1}, Files.readAllBytes(kept));
    }

    @Test
    void shouldRefuseUnexpectedEntriesInATopicDirectory() throws Exception {

        Topic topic = open().create(INVOICES, 2, BILLING).topic();
        Path directory = topics().resolve(topic.id().toString());
        Path extra = Files.createDirectory(directory.resolve("2"),
                PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));

        assertEquals("A partition directory of a topic is not valid", failure());

        Files.delete(extra);
        Path file = Files.createFile(directory.resolve("notes"));
        assertEquals("A partition directory of a topic is not valid", failure());

        Files.delete(file);
        Path stray = Files.createFile(directory.resolve("0").resolve("partition.log.old"));
        assertEquals("A partition directory of a topic is not valid", failure());

        Files.delete(stray);
        open();
    }

    @Test
    void shouldRefusePartitionsThatAreNotPrivate() throws Exception {

        Topic topic = open().create(INVOICES, 1, BILLING).topic();
        Path partition = topics().resolve(topic.id().toString()).resolve("0");
        Path file = partition.resolve(TopicRegistry.PARTITION_LOG_FILE);

        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        assertEquals("A partition log of a topic is not valid", failure());

        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        Files.setPosixFilePermissions(partition, PosixFilePermissions.fromString("rwxr-xr-x"));
        assertEquals("A partition directory of a topic is not valid", failure());

        Files.setPosixFilePermissions(partition, TopicRegistry.PRIVATE_DIRECTORY);
        Files.delete(file);
        Path outside = Files.write(temporary.resolve("outside.log"), new byte[] {1});
        Files.createSymbolicLink(file, outside);
        assertEquals("A partition log of a topic is not valid", failure());
        assertArrayEquals(new byte[] {1}, Files.readAllBytes(outside));
    }

    @Test
    void shouldCheckEveryTopicBeforeCreatingMissingPartitions() throws Exception {

        TopicRegistry registry = open();
        Topic upgraded = registry.create(INVOICES, 2, BILLING).topic();
        Topic damaged = registry.create(PAYMENTS, 1, BILLING).topic();
        Path upgradedDirectory = topics().resolve(upgraded.id().toString());
        deletePartitions(upgradedDirectory);
        Files.createFile(topics().resolve(damaged.id().toString()).resolve("notes"));

        assertEquals("A partition directory of a topic is not valid", failure());
        assertEquals(List.of(), entries(upgradedDirectory));
    }

    private static void deletePartitions(Path directory) throws IOException {
        for (String partition : entries(directory)) {
            Files.delete(directory.resolve(partition).resolve(TopicRegistry.PARTITION_LOG_FILE));
            Files.delete(directory.resolve(partition));
        }
    }

    @Test
    void shouldRefuseMissingTopicDirectories() throws Exception {

        Topic topic = open().create(INVOICES, 1, BILLING).topic();
        deletePartitions(topics().resolve(topic.id().toString()));
        Files.delete(topics().resolve(topic.id().toString()));

        assertEquals("A topic directory is missing", failure());
        assertTrue(Files.exists(metadata()));
    }

    @Test
    void shouldRefuseUnexpectedEntriesInTheTopicsDirectory() throws Exception {

        open();

        Path file = Files.createFile(topics().resolve(UUID.randomUUID().toString()));
        assertEquals("The topics directory holds an entry that is not a topic directory", failure());
        assertTrue(Files.exists(file));
        Files.delete(file);

        Path named = Files.createDirectory(topics().resolve("invoices"),
                PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
        assertEquals("The topics directory holds an entry that is not a topic directory", failure());
        Files.delete(named);

        Path outside = Files.createDirectory(temporary.resolve("outside"));
        Path link = Files.createSymbolicLink(topics().resolve(UUID.randomUUID().toString()), outside);
        assertEquals("The topics directory holds an entry that is not a topic directory", failure());
        assertTrue(Files.exists(outside));
        Files.delete(link);

        Path shared = Files.createDirectory(topics().resolve(UUID.randomUUID().toString()));
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"));
        assertEquals("The topics directory holds an entry that is not a topic directory", failure());
    }

    @Test
    void shouldRefuseATopicsDirectoryThatIsNotPrivate() throws Exception {

        open();
        Files.setPosixFilePermissions(topics(), PosixFilePermissions.fromString("rwxr-x---"));

        assertEquals("The topics directory must be a directory of the broker user with the permissions rwx------",
                failure());
    }

    @Test
    void shouldRefuseATopicsDirectoryThatIsALink() throws Exception {

        Path outside = Files.createDirectory(temporary.resolve("outside"),
                PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
        Files.createSymbolicLink(topics(), outside);

        assertEquals("The topics directory must be a directory of the broker user with the permissions rwx------",
                failure());
    }

    @Test
    void shouldRefuseMetadataThatIsNotARegularFile() throws Exception {

        Path outside = Files.write(temporary.resolve("other.json"),
                "{\"version\":1,\"topics\":[]}".getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(metadata(), outside);

        assertEquals("The topic metadata must be a regular file of the broker user", failure());

        Files.delete(metadata());
        Files.createDirectory(metadata());
        assertEquals("The topic metadata must be a regular file of the broker user", failure());
    }

    @Test
    void shouldRefuseInvalidMetadataAndLeaveItUnchanged() throws Exception {

        byte[] damaged = "{\"version\":1,\"topics\":[{\"id\":".getBytes(StandardCharsets.UTF_8);
        Files.write(metadata(), damaged);

        assertEquals("The topic metadata is not valid", failure());
        assertArrayEquals(damaged, Files.readAllBytes(metadata()));
    }

    @Test
    void shouldRefuseMetadataOfAnotherVersion() throws Exception {

        Files.write(metadata(), "{\"version\":2,\"topics\":[]}".getBytes(StandardCharsets.UTF_8));

        assertEquals("The topic metadata has an unsupported version", failure());
    }

    @Test
    void shouldRequireLockedStorage() throws Exception {

        storage.close();

        assertEquals("The data directory is not locked", failure());
    }

    // ========================================================
    // Concurrency
    // ========================================================

    private static <T> List<Future<T>> runTogether(int threads, Callable<T> action) throws Exception {

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<T>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return action.call();
                }));
            }
            start.countDown();
            for (Future<T> result : results) {
                try {
                    result.get(60, TimeUnit.SECONDS);
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // Inspected by the caller.
                }
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private static TopicException.Reason reasonOf(Future<?> result) {
        try {
            result.get();
            return null;
        } catch (java.util.concurrent.ExecutionException exception) {
            return ((TopicException) exception.getCause()).reason();
        } catch (InterruptedException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    void shouldCreateATopicOnceWhenRequestedConcurrently() throws Exception {

        TopicRegistry registry = open();

        List<Future<TopicRegistry.Creation>> results =
                runTogether(16, () -> registry.create(INVOICES, 4, BILLING));

        List<TopicRegistry.Creation> creations = new ArrayList<>();
        for (Future<TopicRegistry.Creation> result : results) {
            creations.add(result.get());
        }

        assertEquals(1, creations.stream().filter(TopicRegistry.Creation::created).count());
        assertEquals(1, creations.stream().map(creation -> creation.topic().id()).distinct().count());
        assertEquals(1, entries(topics()).size());
        assertEquals(1, TopicMetadata.read(Files.readAllBytes(metadata())).size());
    }

    @Test
    void shouldKeepOneOfConflictingConcurrentCreations() throws Exception {

        TopicRegistry registry = open();
        AtomicInteger next = new AtomicInteger();

        List<Future<TopicRegistry.Creation>> results = runTogether(16,
                () -> registry.create(INVOICES, 1 + next.getAndIncrement() % 8, BILLING));

        int created = 0;
        int conflicts = 0;
        for (Future<TopicRegistry.Creation> result : results) {
            TopicException.Reason reason = reasonOf(result);
            if (reason == null) {
                created += result.get().created() ? 1 : 0;
            } else {
                assertEquals(TopicException.Reason.TOPIC_EXISTS, reason);
                conflicts++;
            }
        }

        Topic winner = registry.require(Principal.ADMIN, INVOICES);

        assertEquals(1, created);
        assertEquals(16 - 2, conflicts, "Only the one other request with the same count succeeds");
        assertEquals(List.of(winner.id().toString()), entries(topics()));
        assertEquals(List.of(winner), TopicMetadata.read(Files.readAllBytes(metadata())));
    }

    @Test
    void shouldNotExceedTheQuotaUnderConcurrentCreation() throws Exception {

        TopicRegistry registry = open(limits(4, 5, 100));
        AtomicInteger next = new AtomicInteger();

        List<Future<TopicRegistry.Creation>> results = runTogether(20,
                () -> registry.create(new ResourceName("topic-" + next.getAndIncrement()), 1, BILLING));

        long created = 0;
        long refusals = 0;
        for (Future<TopicRegistry.Creation> result : results) {
            TopicException.Reason reason = reasonOf(result);
            if (reason == null) {
                created++;
            } else {
                assertEquals(TopicException.Reason.QUOTA_EXCEEDED, reason);
                refusals++;
            }
        }

        assertEquals(5, created);
        assertEquals(15, refusals);
        assertEquals(5, entries(topics()).size());
        assertEquals(5, TopicMetadata.read(Files.readAllBytes(metadata())).size());
    }

    @Test
    void shouldLookUpWhileTopicsAreCreated() throws Exception {

        TopicRegistry registry = open();
        AtomicInteger next = new AtomicInteger();
        List<String> problems = Collections.synchronizedList(new ArrayList<>());

        runTogether(8, () -> {
            for (int i = 0; i < 10; i++) {
                ResourceName name = new ResourceName("topic-" + next.getAndIncrement());
                registry.create(name, 1, BILLING);
                if (!registry.require(BILLING_CLIENT, name).name().equals(name)) {
                    problems.add(name.value());
                }
                int listed = registry.list(Principal.ADMIN).size();
                if (listed < 1 || listed > 80) {
                    problems.add("listed " + listed);
                }
            }
            return null;
        });

        assertEquals(List.of(), problems);
        assertEquals(80, registry.topicCount());
        assertEquals(80, open().topicCount());
    }

    // ========================================================
    // Failures
    // ========================================================

    private static final class FailingFiles implements TopicRegistry.TopicFiles {

        volatile boolean failDirectory;
        volatile boolean failMetadataBeforeReplace;
        volatile boolean failMetadataAfterReplace;

        @Override
        public void createTopic(Path directory, int partitions) throws IOException {
            if (failDirectory) {
                // Fails part way: the topic directory and its first partition exist.
                Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(TopicRegistry.PRIVATE_DIRECTORY));
                TopicRegistry.completePartitions(directory, 1);
                throw new IOException("injected");
            }
            TopicRegistry.DURABLE_FILES.createTopic(directory, partitions);
        }

        @Override
        public void replace(Path target, byte[] content) throws IOException {
            if (failMetadataBeforeReplace) {
                throw new IOException("injected");
            }
            TopicRegistry.DURABLE_FILES.replace(target, content);
            if (failMetadataAfterReplace) {
                throw new IOException("injected");
            }
        }
    }

    @Test
    void shouldNotCreateATopicWhenItsDirectoryFails() throws Exception {

        FailingFiles files = new FailingFiles();
        TopicRegistry registry = open(files);
        files.failDirectory = true;

        assertEquals(TopicException.Reason.STORAGE_FAILED, refused(() -> registry.create(INVOICES, 3, BILLING)));
        assertEquals(List.of(), entries(topics()));
        assertEquals(List.of(), registry.list(Principal.ADMIN));
        assertFalse(Files.exists(metadata()));
        assertTrue(logs.contains("Topic directory could not be created: IOException"), logs.toString());

        files.failDirectory = false;
        assertTrue(registry.create(INVOICES, 1, BILLING).created());
    }

    @Test
    void shouldDisableCreationWhenTheMetadataWriteFailsBeforeTheReplace() throws Exception {

        TopicRegistry registry = open();
        Topic existing = registry.create(PAYMENTS, 1, BILLING).topic();
        byte[] stored = Files.readAllBytes(metadata());

        FailingFiles files = new FailingFiles();
        TopicRegistry failing = open(files);
        files.failMetadataBeforeReplace = true;

        assertEquals(TopicException.Reason.STORAGE_FAILED, refused(() -> failing.create(INVOICES, 1, BILLING)));
        assertTrue(failing.isCreationDisabled());
        assertTrue(logs.contains("Topic metadata could not be written: IOException; "
                + "topic creation is disabled until restart"), logs.toString());

        files.failMetadataBeforeReplace = false;
        assertEquals(TopicException.Reason.CREATION_DISABLED,
                refused(() -> failing.create(new ResourceName("refunds"), 1, BILLING)));
        assertEquals(TopicException.Reason.TOPIC_NOT_FOUND, refused(() -> failing.require(Principal.ADMIN, INVOICES)));
        assertEquals(List.of(existing), failing.list(Principal.ADMIN));
        assertFalse(failing.create(PAYMENTS, 1, BILLING).created());
        assertArrayEquals(stored, Files.readAllBytes(metadata()));

        // The restart removes the unfinished directory of the failed creation.
        TopicRegistry restarted = open();
        assertEquals(List.of(existing), restarted.list(Principal.ADMIN));
        assertEquals(List.of(existing.id().toString()), entries(topics()));
        assertTrue(restarted.create(INVOICES, 1, BILLING).created());
    }

    @Test
    void shouldFindTheTopicAfterRestartWhenTheMetadataWasReplacedBeforeTheFailure() throws Exception {

        FailingFiles files = new FailingFiles();
        TopicRegistry failing = open(files);
        files.failMetadataAfterReplace = true;

        assertEquals(TopicException.Reason.STORAGE_FAILED, refused(() -> failing.create(INVOICES, 4, BILLING)));
        assertEquals(TopicException.Reason.TOPIC_NOT_FOUND, refused(() -> failing.require(Principal.ADMIN, INVOICES)));

        TopicRegistry restarted = open();
        Topic topic = restarted.require(Principal.ADMIN, INVOICES);

        assertEquals(4, topic.partitions());
        assertEquals(List.of(topic.id().toString()), entries(topics()));
        assertFalse(restarted.create(INVOICES, 4, BILLING).created());
    }

    @Test
    void shouldRequireItsArguments() throws Exception {

        TopicRegistry registry = open();

        assertThrows(NullPointerException.class, () -> registry.create(null, 1, BILLING));
        assertThrows(NullPointerException.class, () -> registry.create(INVOICES, 1, null));
        assertThrows(NullPointerException.class, () -> registry.list(null));
        assertThrows(NullPointerException.class, () -> registry.require(null, INVOICES));
        assertThrows(NullPointerException.class,
                () -> TopicRegistry.open(null, BrokerLimits.DEFAULTS, CLIENTS, CLOCK, logs::add));
    }
}
