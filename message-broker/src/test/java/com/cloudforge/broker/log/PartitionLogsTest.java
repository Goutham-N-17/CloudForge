package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartitionLogsTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC);
    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName INVOICES = new ResourceName("invoices");
    private static final ResourceName PAYMENTS = new ResourceName("payments");

    @TempDir
    Path temporary;

    private StorageRoot storage;
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<PartitionLogs> opened = new ArrayList<>();

    @BeforeEach
    void lock() throws StorageException {
        storage = StorageRoot.open(temporary.resolve("data"));
    }

    @AfterEach
    void release() {
        opened.forEach(PartitionLogs::close);
        storage.close();
    }

    private TopicRegistry registry() throws StorageException {
        return TopicRegistry.open(storage, BrokerLimits.DEFAULTS, Set.of(BILLING), CLOCK, logs::add);
    }

    private PartitionLogs open(TopicRegistry registry) throws StorageException {
        PartitionLogs partitionLogs = PartitionLogs.open(registry, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK,
                logs::add);
        opened.add(partitionLogs);
        return partitionLogs;
    }

    private static List<RecordInput> one(String value) {
        return List.of(RecordInput.of(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void shouldOpenEveryPartitionOfTheStoredTopics() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 3, BILLING).topic();
        Topic payments = registry.create(PAYMENTS, 2, BILLING).topic();

        PartitionLogs partitionLogs = open(registry);

        assertEquals(5, partitionLogs.openCount());
        assertEquals(0, partitionLogs.quarantinedCount());
        assertSame(partitionLogs.log(invoices, 2), partitionLogs.log(invoices, 2));
        assertNotSame(partitionLogs.log(invoices, 0), partitionLogs.log(payments, 0));
    }

    @Test
    void shouldKeepPartitionsOfATopicApart() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 2, BILLING).topic();
        PartitionLogs partitionLogs = open(registry);

        partitionLogs.log(invoices, 0).append(one("a"));
        partitionLogs.log(invoices, 0).append(one("b"));
        partitionLogs.log(invoices, 1).append(one("c"));

        assertEquals(2, partitionLogs.log(invoices, 0).end().nextOffset());
        assertEquals(1, partitionLogs.log(invoices, 1).end().nextOffset());
        assertEquals(partitionLogs.log(invoices, 1).end().position(),
                Files.size(registry.partitionLogFile(invoices, 1)));
    }

    @Test
    void shouldOpenTheLogsOfATopicCreatedLater() throws Exception {

        TopicRegistry registry = registry();
        PartitionLogs partitionLogs = open(registry);
        Topic invoices = registry.create(INVOICES, 2, BILLING).topic();

        assertEquals(0, partitionLogs.openCount());
        assertEquals(0, partitionLogs.log(invoices, 1).append(one("a")).baseOffset());
        assertEquals(1, partitionLogs.openCount());
    }

    @Test
    void shouldResumeEveryPartitionAfterARestart() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 2, BILLING).topic();
        PartitionLogs first = open(registry);
        first.log(invoices, 0).append(one("a"));
        first.log(invoices, 1).append(List.of(RecordInput.of(new byte[1]), RecordInput.of(new byte[2])));
        first.close();

        PartitionLogs second = open(registry());

        assertEquals(1, second.log(invoices, 0).end().nextOffset());
        assertEquals(2, second.log(invoices, 1).end().nextOffset());
        assertEquals(2, second.log(invoices, 1).append(one("b")).baseOffset());
    }

    @Test
    void shouldOpenADamagedPartitionAsQuarantined() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 2, BILLING).topic();
        PartitionLogs first = open(registry);
        first.log(invoices, 1).append(one("a"));
        first.close();

        Path file = registry.partitionLogFile(invoices, 1);
        byte[] damaged = Files.readAllBytes(file);
        damaged[damaged.length - 1] ^= 1;
        Files.write(file, damaged);

        PartitionLogs second = open(registry());

        assertEquals(1, second.quarantinedCount());
        assertEquals(1, second.unavailableCount());
        assertEquals(PartitionLog.State.QUARANTINED, second.log(invoices, 1).state());
        assertEquals(PartitionLog.State.AVAILABLE, second.log(invoices, 0).state());
        assertEquals(LogException.Reason.UNAVAILABLE,
                assertThrows(LogException.class, () -> second.log(invoices, 1).append(one("b"))).reason());
        assertArrayEquals(damaged, Files.readAllBytes(file));
        assertTrue(logs.contains("Partition invoices/1 is quarantined: The frame checksum does not match at byte 0; "
                + "the log is left unchanged"), logs.toString());
    }

    @Test
    void shouldCountFencedPartitionsAsUnavailable() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 3, BILLING).topic();
        PartitionLogs partitionLogs = open(registry);

        assertEquals(0, partitionLogs.unavailableCount());

        // A closed channel makes the next write fail, as a failing device would.
        partitionLogs.log(invoices, 1).close();
        assertEquals(LogException.Reason.UNAVAILABLE,
                assertThrows(LogException.class, () -> partitionLogs.log(invoices, 1).append(one("a"))).reason());

        assertEquals(PartitionLog.State.FENCED, partitionLogs.log(invoices, 1).state());
        assertEquals(1, partitionLogs.unavailableCount());
        assertEquals(0, partitionLogs.quarantinedCount());
        assertEquals(0, partitionLogs.log(invoices, 2).append(one("b")).baseOffset());
    }

    @Test
    void shouldFailToStartWhenAPartitionLogCannotBeOpened() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 1, BILLING).topic();
        Files.delete(registry.partitionLogFile(invoices, 0));

        StorageException failure = assertThrows(StorageException.class,
                () -> PartitionLogs.open(registry, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK, logs::add));

        assertEquals("A partition log could not be opened", failure.getMessage());
    }

    @Test
    void shouldRefuseALaterLogThatCannotBeOpened() throws Exception {

        TopicRegistry registry = registry();
        PartitionLogs partitionLogs = open(registry);
        Topic invoices = registry.create(INVOICES, 1, BILLING).topic();
        Files.delete(registry.partitionLogFile(invoices, 0));

        LogException failure = assertThrows(LogException.class, () -> partitionLogs.log(invoices, 0));

        assertEquals(LogException.Reason.UNAVAILABLE, failure.reason());
        assertTrue(logs.contains("Partition invoices/0 could not be opened: NoSuchFileException"), logs.toString());
    }

    @Test
    void shouldRefusePartitionsOutsideTheTopic() throws Exception {

        TopicRegistry registry = registry();
        Topic invoices = registry.create(INVOICES, 2, BILLING).topic();
        PartitionLogs partitionLogs = open(registry);

        assertThrows(IllegalArgumentException.class, () -> partitionLogs.log(invoices, 2));
        assertThrows(IllegalArgumentException.class, () -> partitionLogs.log(invoices, -1));
        assertThrows(NullPointerException.class, () -> partitionLogs.log(null, 0));
    }

    @Test
    void shouldRequireItsArguments() throws Exception {

        TopicRegistry registry = registry();

        assertThrows(NullPointerException.class,
                () -> PartitionLogs.open(null, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK, logs::add));
        assertThrows(NullPointerException.class,
                () -> PartitionLogs.open(registry, null, SyncPolicy.ALWAYS, CLOCK, logs::add));
        assertThrows(NullPointerException.class,
                () -> PartitionLogs.open(registry, BrokerLimits.DEFAULTS, null, CLOCK, logs::add));
        assertThrows(NullPointerException.class,
                () -> PartitionLogs.open(registry, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, null, logs::add));
        assertThrows(NullPointerException.class,
                () -> PartitionLogs.open(registry, BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, CLOCK, null));
    }
}
