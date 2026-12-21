package com.cloudforge.broker.group;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.RecordInput;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class GroupOffsetsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");
    private static final ResourceName READERS = new ResourceName("readers");
    private static final ResourceName AUDIT = new ResourceName("audit");
    private static final UUID INVOICES = UUID.fromString("6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10");
    private static final UUID REFUNDS = UUID.fromString("0b7e3c1d-2a44-4f6b-8c9d-5e1f2a3b4c5d");

    @TempDir
    Path temporary;

    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<GroupOffsets> opened = new ArrayList<>();

    @AfterEach
    void closeAll() {
        opened.forEach(GroupOffsets::close);
    }

    private static BrokerLimits limits(long minFreeDiskBytes) {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(), d.maxPartitionBytes(),
                minFreeDiskBytes, d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    private GroupOffsets open() throws StorageException {
        return open(GroupOffsets.COMPACT_BYTES);
    }

    private GroupOffsets open(long compactBytes) throws StorageException {
        GroupOffsets offsets = GroupOffsets.open(temporary, limits(0), CLOCK, logs::add, compactBytes);
        opened.add(offsets);
        return offsets;
    }

    private void close(GroupOffsets offsets) {
        offsets.close();
        opened.remove(offsets);
    }

    private Path journal() {
        return temporary.resolve(GroupOffsets.FILE_NAME);
    }

    private static SortedMap<Integer, Long> offsets(long... pairs) {
        SortedMap<Integer, Long> map = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((int) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static GroupOffsets.OffsetException.Reason refused(GroupOffsets offsets, SortedMap<Integer, Long> wanted) {
        return assertThrows(GroupOffsets.OffsetException.class,
                () -> offsets.commit(BILLING, READERS, INVOICES, wanted)).reason();
    }

    // ========================================================
    // Commit semantics
    // ========================================================

    @Test
    void shouldStoreTheNextOffsetsOfAGroup() throws Exception {

        GroupOffsets offsets = open();

        SortedMap<Integer, Long> committed = offsets.commit(BILLING, READERS, INVOICES, offsets(2, 17, 0, 5));

        assertEquals(offsets(0, 5, 2, 17), committed);
        assertEquals(offsets(0, 5, 2, 17), offsets.committed(BILLING, READERS, INVOICES));
        assertEquals(List.of(0, 2), new ArrayList<>(committed.keySet()), "Ordered by partition");
        assertTrue(offsets.journalBytes() > 0);
        assertEquals(1, offsets.scopeCount());
    }

    @Test
    void shouldMergeCommitsOfDifferentPartitions() throws Exception {

        GroupOffsets offsets = open();
        offsets.commit(BILLING, READERS, INVOICES, offsets(0, 5));
        offsets.commit(BILLING, READERS, INVOICES, offsets(3, 9));

        assertEquals(offsets(0, 5, 3, 9), offsets.committed(BILLING, READERS, INVOICES));
    }

    @Test
    void shouldAcceptTheSameOffsetsAgainWithoutWriting() throws Exception {

        GroupOffsets offsets = open();
        offsets.commit(BILLING, READERS, INVOICES, offsets(0, 5, 1, 7));
        long bytes = offsets.journalBytes();

        assertEquals(offsets(0, 5, 1, 7), offsets.commit(BILLING, READERS, INVOICES, offsets(0, 5, 1, 7)));
        assertEquals(offsets(0, 5, 1, 7), offsets.commit(BILLING, READERS, INVOICES, offsets(1, 7)));
        assertEquals(bytes, offsets.journalBytes());
    }

    @Test
    void shouldRefuseTheWholeCommitWhenAnOffsetMovesBackwards() throws Exception {

        GroupOffsets offsets = open();
        offsets.commit(BILLING, READERS, INVOICES, offsets(0, 5, 1, 5));
        long bytes = offsets.journalBytes();

        assertEquals(GroupOffsets.OffsetException.Reason.REGRESSION, refused(offsets, offsets(0, 6, 1, 4)));
        assertEquals(GroupOffsets.OffsetException.Reason.REGRESSION, refused(offsets, offsets(0, 4)));

        assertEquals(offsets(0, 5, 1, 5), offsets.committed(BILLING, READERS, INVOICES));
        assertEquals(bytes, offsets.journalBytes());
    }

    @Test
    void shouldAcceptOffsetZeroForANewPartition() throws Exception {

        GroupOffsets offsets = open();

        assertEquals(offsets(0, 0), offsets.commit(BILLING, READERS, INVOICES, offsets(0, 0)));
        assertTrue(offsets.journalBytes() > 0, "A first commit is stored even at offset 0");
    }

    @Test
    void shouldRefuseInvalidArguments() throws Exception {

        GroupOffsets offsets = open();

        assertThrows(IllegalArgumentException.class, () -> offsets.commit(BILLING, READERS, INVOICES, offsets()));
        assertThrows(IllegalArgumentException.class, () -> offsets.commit(BILLING, READERS, INVOICES, offsets(-1, 0)));
        assertThrows(IllegalArgumentException.class, () -> offsets.commit(BILLING, READERS, INVOICES, offsets(0, -1)));
    }

    @Test
    void shouldKeepGroupsClientsAndTopicsApart() throws Exception {

        GroupOffsets offsets = open();
        offsets.commit(BILLING, READERS, INVOICES, offsets(0, 10));
        offsets.commit(BILLING, AUDIT, INVOICES, offsets(0, 3));
        offsets.commit(SHIPPING, READERS, INVOICES, offsets(0, 7));
        offsets.commit(BILLING, READERS, REFUNDS, offsets(0, 1));

        assertEquals(offsets(0, 10), offsets.committed(BILLING, READERS, INVOICES));
        assertEquals(offsets(0, 3), offsets.committed(BILLING, AUDIT, INVOICES));
        assertEquals(offsets(0, 7), offsets.committed(SHIPPING, READERS, INVOICES));
        assertEquals(offsets(0, 1), offsets.committed(BILLING, READERS, REFUNDS));
        assertEquals(offsets(), offsets.committed(SHIPPING, AUDIT, INVOICES));
        assertEquals(4, offsets.scopeCount());

        // A lower offset of another group is no regression.
        offsets.commit(BILLING, AUDIT, INVOICES, offsets(0, 4));
        assertEquals(offsets(0, 10), offsets.committed(BILLING, READERS, INVOICES));
    }

    // ========================================================
    // Durability and recovery
    // ========================================================

    @Test
    void shouldReplayEveryCommitAfterARestart() throws Exception {

        GroupOffsets first = open();
        first.commit(BILLING, READERS, INVOICES, offsets(0, 5, 1, 2));
        first.commit(BILLING, READERS, INVOICES, offsets(1, 9));
        first.commit(BILLING, AUDIT, INVOICES, offsets(2, 4));
        first.commit(SHIPPING, READERS, REFUNDS, offsets(0, 1));
        close(first);

        GroupOffsets second = open();

        assertEquals(offsets(0, 5, 1, 9), second.committed(BILLING, READERS, INVOICES));
        assertEquals(offsets(2, 4), second.committed(BILLING, AUDIT, INVOICES));
        assertEquals(offsets(0, 1), second.committed(SHIPPING, READERS, REFUNDS));
        assertEquals(GroupOffsets.OffsetException.Reason.REGRESSION, refused(second, offsets(1, 8)));
    }

    @Test
    void shouldCreateAPrivateJournal() throws Exception {

        open();

        assertTrue(Files.isRegularFile(journal()));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(journal())));
    }

    @Test
    void shouldRefuseAJournalWithOtherPermissions() throws Exception {

        close(open());
        Files.setPosixFilePermissions(journal(), PosixFilePermissions.fromString("rw-r--r--"));

        StorageException refused = assertThrows(StorageException.class, this::open);
        assertEquals("The consumer-group offsets file is not valid", refused.getMessage());
    }

    @Test
    void shouldRefuseALinkAsJournal() throws Exception {

        Path target = temporary.resolve("elsewhere");
        Files.createFile(target, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.createSymbolicLink(journal(), target);

        StorageException refused = assertThrows(StorageException.class, this::open);
        assertEquals("The consumer-group offsets file is not valid", refused.getMessage());
    }

    @Test
    void shouldRemoveAnIncompleteLastCommit() throws Exception {

        GroupOffsets first = open();
        first.commit(BILLING, READERS, INVOICES, offsets(0, 5));
        long bytes = first.journalBytes();
        close(first);

        // A frame whose write stopped after its first 10 bytes.
        byte[] frame = new byte[10];
        frame[3] = 60;
        frame[8] = 1;
        Files.write(journal(), frame, StandardOpenOption.APPEND);

        GroupOffsets second = open();

        assertEquals(offsets(0, 5), second.committed(BILLING, READERS, INVOICES));
        assertEquals(bytes, Files.size(journal()));
        assertTrue(logs.stream().anyMatch(line -> line.contains("removed 10 bytes of an incomplete record")), logs.toString());
    }

    @Test
    void shouldStopOnADamagedJournalAndLeaveItUnchanged() throws Exception {

        GroupOffsets first = open();
        first.commit(BILLING, READERS, INVOICES, offsets(0, 5));
        first.commit(BILLING, READERS, INVOICES, offsets(0, 6));
        close(first);

        try (RandomAccessFile file = new RandomAccessFile(journal().toFile(), "rw")) {
            file.seek(40);
            int value = file.read();
            file.seek(40);
            file.write(value ^ 0xff);
        }
        byte[] damaged = Files.readAllBytes(journal());

        StorageException refused = assertThrows(StorageException.class, this::open);

        assertEquals("The consumer-group offsets are damaged", refused.getMessage());
        assertArrayEquals(damaged, Files.readAllBytes(journal()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not json",
            "[]",
            "{}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\"}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":1},\"x\":1}",
            "{\"client\":\"Billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":1}}",
            "{\"client\":\"billing\",\"group\":\"../x\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"invoices\",\"offsets\":{\"0\":1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6F0C2A54-8D1E-4C8A-9A51-3F4B2D7E9C10\",\"offsets\":{\"0\":1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"-1\":1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"01\":1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":-1}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":1.5}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":\"1\"}}",
            "{\"client\":\"billing\",\"group\":\"readers\",\"topic\":\"6f0c2a54-8d1e-4c8a-9a51-3f4b2d7e9c10\",\"offsets\":{\"0\":1,\"0\":2}}"
    })
    void shouldStopOnACommitRecordThatIsNotValid(String content) throws Exception {

        Files.createFile(journal(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try (PartitionLog log = PartitionLog.open(journal(), "check", limits(0), SyncPolicy.ALWAYS, CLOCK, line -> { })) {
            log.append(List.of(RecordInput.of(content.getBytes(StandardCharsets.UTF_8))));
        }

        StorageException refused = assertThrows(StorageException.class, this::open);

        assertEquals("The consumer-group offsets are not valid", refused.getMessage());
    }

    @Test
    void shouldRefuseCommitsWhenTheStorageIsFull() throws Exception {

        GroupOffsets offsets = GroupOffsets.open(temporary, limits(BrokerLimits.TIB), CLOCK, logs::add);
        opened.add(offsets);

        assertEquals(GroupOffsets.OffsetException.Reason.STORAGE_FULL, refused(offsets, offsets(0, 1)));
        assertEquals(offsets(), offsets.committed(BILLING, READERS, INVOICES));
    }

    @Test
    void shouldRefuseCommitsAfterTheJournalClosed() throws Exception {

        GroupOffsets offsets = open();
        offsets.commit(BILLING, READERS, INVOICES, offsets(0, 1));
        offsets.close();

        assertEquals(GroupOffsets.OffsetException.Reason.UNAVAILABLE, refused(offsets, offsets(0, 2)));
        assertEquals(offsets(0, 1), offsets.committed(BILLING, READERS, INVOICES));
    }

    // ========================================================
    // Compaction
    // ========================================================

    @Test
    void shouldCompactTheJournalAndKeepEveryOffset() throws Exception {

        GroupOffsets offsets = open(4_096);
        Map<String, Long> expected = new TreeMap<>();

        // Commits that are never repeated, so only the compaction carries them over:
        // the first and last group, which stay quiet, and one partition of a busy group.
        for (int group : new int[] {0, 1, 3}) {
            offsets.commit(BILLING, new ResourceName("group-" + group), INVOICES, offsets(7, 70 + group));
            expected.put(group + "/7", 70L + group);
        }

        for (int round = 1; round <= 60; round++) {
            for (int group = 1; group < 3; group++) {
                ResourceName name = new ResourceName("group-" + group);
                offsets.commit(BILLING, name, INVOICES, offsets(round % 4, round * 10L + group));
                expected.put(group + "/" + (round % 4), round * 10L + group);
            }
        }

        assertTrue(logs.stream().anyMatch(line -> line.startsWith("Consumer-group offsets compacted: 4 groups")),
                logs.toString());
        assertTrue(offsets.journalBytes() <= 2 * 4_096, "journal " + offsets.journalBytes());
        assertFalse(Files.exists(temporary.resolve(GroupOffsets.COMPACT_FILE_NAME)));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(journal())));

        Map<String, Long> live = snapshot(offsets);
        assertEquals(expected, live);
        close(offsets);

        assertEquals(expected, snapshot(open(4_096)));
    }

    private static Map<String, Long> snapshot(GroupOffsets offsets) {
        Map<String, Long> values = new TreeMap<>();
        for (int group = 0; group < 4; group++) {
            int g = group;
            offsets.committed(BILLING, new ResourceName("group-" + group), INVOICES)
                    .forEach((partition, offset) -> values.put(g + "/" + partition, offset));
        }
        return values;
    }

    @Test
    void shouldNotCompactAgainWhileTheCompactedJournalIsLarge() throws Exception {

        GroupOffsets offsets = open(1_024);

        // 40 groups make a compacted journal larger than the threshold.
        for (int group = 0; group < 40; group++) {
            offsets.commit(BILLING, new ResourceName("group-" + group), INVOICES, offsets(0, 1));
        }
        long compactions = logs.stream().filter(line -> line.startsWith("Consumer-group offsets compacted")).count();
        for (int group = 0; group < 5; group++) {
            offsets.commit(BILLING, new ResourceName("group-" + group), INVOICES, offsets(0, 2));
        }

        assertEquals(compactions, logs.stream().filter(line -> line.startsWith("Consumer-group offsets compacted"))
                .count(), "Compaction waits until the journal doubled");
    }

    @Test
    void shouldIgnoreACompactionThatStoppedBeforeItsRename() throws Exception {

        GroupOffsets first = open();
        first.commit(BILLING, READERS, INVOICES, offsets(0, 5));
        close(first);

        Path leftover = temporary.resolve(GroupOffsets.COMPACT_FILE_NAME);
        Files.write(leftover, new byte[]{1, 2, 3});

        GroupOffsets second = open();

        assertFalse(Files.exists(leftover));
        assertEquals(offsets(0, 5), second.committed(BILLING, READERS, INVOICES));
    }

    // ========================================================
    // Concurrency
    // ========================================================

    @Test
    void shouldNeverMoveProgressBackwardsUnderConcurrentCommits() throws Exception {

        GroupOffsets offsets = open(8_192);
        int threads = 8;
        Map<Integer, Long> highestAccepted = new ConcurrentHashMap<>();
        AtomicBoolean committing = new AtomicBoolean(true);
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(threads + 2);

        try {
            List<Future<?>> committers = new ArrayList<>();

            for (int t = 0; t < threads; t++) {
                committers.add(executor.submit(() -> {
                    for (int n = 0; n < 150; n++) {
                        int partition = ThreadLocalRandom.current().nextInt(4);
                        long offset = ThreadLocalRandom.current().nextLong(1_000);
                        try {
                            SortedMap<Integer, Long> after = offsets.commit(BILLING, READERS, INVOICES,
                                    offsets(partition, offset));
                            assertTrue(after.get(partition) >= offset);
                            highestAccepted.merge(partition, offset, Math::max);
                        } catch (GroupOffsets.OffsetException exception) {
                            assertEquals(GroupOffsets.OffsetException.Reason.REGRESSION, exception.reason());
                        }
                    }
                    return null;
                }));
            }

            List<Future<?>> readers = new ArrayList<>();
            for (int r = 0; r < 2; r++) {
                readers.add(executor.submit(() -> {
                    Map<Integer, Long> last = new TreeMap<>();
                    try {
                        while (committing.get()) {
                            offsets.committed(BILLING, READERS, INVOICES).forEach((partition, offset) -> {
                                Long before = last.put(partition, offset);
                                assertTrue(before == null || offset >= before, "Progress moved backwards");
                            });
                        }
                    } catch (Throwable failure) {
                        failures.add(failure);
                    }
                    return null;
                }));
            }

            for (Future<?> committer : committers) {
                committer.get(60, TimeUnit.SECONDS);
            }
            committing.set(false);
            for (Future<?> reader : readers) {
                reader.get(30, TimeUnit.SECONDS);
            }
        } finally {
            committing.set(false);
            executor.shutdownNow();
        }

        assertEquals(List.of(), failures);
        SortedMap<Integer, Long> expected = new TreeMap<>(highestAccepted);
        assertEquals(expected, offsets.committed(BILLING, READERS, INVOICES));
        close(offsets);

        assertEquals(expected, open(8_192).committed(BILLING, READERS, INVOICES));
    }
}
