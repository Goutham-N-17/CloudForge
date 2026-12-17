package com.cloudforge.broker.partition;

import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartitionSelectorTest {

    private static final OptionalInt NO_PARTITION = OptionalInt.empty();
    private static final Optional<byte[]> NO_KEY = Optional.empty();

    private static Topic topic(int partitions) {
        return new Topic(UUID.randomUUID(), new ResourceName("invoices"), partitions,
                new ResourceName("billing"), Instant.parse("2026-12-17T10:00:00Z"));
    }

    private static Optional<byte[]> key(String text) {
        return Optional.of(text.getBytes(StandardCharsets.UTF_8));
    }

    private static TopicException.Reason refused(Topic topic, int partition) {
        return assertThrows(TopicException.class,
                () -> new PartitionSelector().select(topic, OptionalInt.of(partition), NO_KEY)).reason();
    }

    // ========================================================
    // Keyed routing
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            // key in hex, partitions, expected partition (from the reference hash)
            "'', 7, 0",
            "61, 7, 4",
            "6162, 32, 31",
            "616263, 7, 6",
            "6162636465, 32, 22",
            "74657374, 4, 3",
            "fffe0080, 7, 6",
            "696e766f6963652dc3a9e282ac, 32, 9",
            "6f726465722d3432, 7, 6",
            "637573746f6d65722d37, 3, 1"
    })
    void shouldMapAKeyToTheDocumentedPartition(String hex, int partitions, int expected) throws Exception {

        Optional<byte[]> key = Optional.of(HexFormat.of().parseHex(hex));

        assertEquals(expected, new PartitionSelector().select(topic(partitions), NO_PARTITION, key));
        assertEquals(expected, PartitionSelector.partitionOfKey(key.get(), partitions));
    }

    @Test
    void shouldMapTheSameKeyToTheSamePartitionAfterARestart() throws Exception {

        Topic topic = topic(12);
        PartitionSelector before = new PartitionSelector();
        PartitionSelector after = new PartitionSelector();

        for (int i = 0; i < 10_000; i++) {
            Optional<byte[]> key = key("customer-" + i);
            int first = before.select(topic, NO_PARTITION, key);

            assertEquals(first, before.select(topic, NO_PARTITION, key));
            assertEquals(first, after.select(topic, NO_PARTITION, key));
            assertTrue(first >= 0 && first < 12);
        }
    }

    @Test
    void shouldUseTheKeyBytesNotTheirText() throws Exception {

        Topic topic = topic(32);
        PartitionSelector selector = new PartitionSelector();

        // The same text in two encodings is two different keys.
        byte[] utf8 = "café".getBytes(StandardCharsets.UTF_8);
        byte[] latin1 = "café".getBytes(StandardCharsets.ISO_8859_1);

        assertEquals(Math.floorMod(Murmur3.hash32(utf8, 0), 32), selector.select(topic, NO_PARTITION, Optional.of(utf8)));
        assertEquals(Math.floorMod(Murmur3.hash32(latin1, 0), 32),
                selector.select(topic, NO_PARTITION, Optional.of(latin1)));
    }

    @Test
    void shouldMapEveryHashIntoTheTopic() {

        int[] hashes = {Integer.MIN_VALUE, Integer.MIN_VALUE + 1, -33, -32, -31, -1, 0, 1, 31, 32,
                Integer.MAX_VALUE - 1, Integer.MAX_VALUE};

        for (int partitions = 1; partitions <= Topic.MAX_PARTITIONS; partitions++) {
            for (int hash : hashes) {
                int partition = PartitionSelector.partitionOfHash(hash, partitions);
                assertTrue(partition >= 0 && partition < partitions, hash + " " + partitions + " " + partition);
                assertEquals(Math.floorMod((long) hash, partitions), partition);
            }
        }

        // Math.abs(Integer.MIN_VALUE) is negative; floorMod is not.
        assertEquals(0, PartitionSelector.partitionOfHash(Integer.MIN_VALUE, 32));
        assertEquals(1, PartitionSelector.partitionOfHash(Integer.MIN_VALUE, 3));
        assertEquals(6, PartitionSelector.partitionOfHash(-1, 7));
        assertEquals(1, PartitionSelector.partitionOfHash(Integer.MAX_VALUE, 7));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void shouldRejectAPartitionCountBelowOne(int partitions) {
        assertThrows(IllegalArgumentException.class, () -> PartitionSelector.partitionOfHash(5, partitions));
    }

    @Test
    void shouldSpreadKeysOverThePartitions() throws Exception {

        Topic topic = topic(8);
        PartitionSelector selector = new PartitionSelector();
        int[] counts = new int[8];

        for (int i = 0; i < 80_000; i++) {
            counts[selector.select(topic, NO_PARTITION, key("customer-" + i))]++;
        }

        for (int count : counts) {
            assertTrue(count > 9_000 && count < 11_000, java.util.Arrays.toString(counts));
        }
    }

    // ========================================================
    // Unkeyed routing
    // ========================================================

    @Test
    void shouldTakeThePartitionsInTurn() throws Exception {

        Topic topic = topic(3);
        PartitionSelector selector = new PartitionSelector();
        List<Integer> chosen = new ArrayList<>();

        for (int i = 0; i < 7; i++) {
            chosen.add(selector.select(topic, NO_PARTITION, NO_KEY));
        }

        assertEquals(List.of(0, 1, 2, 0, 1, 2, 0), chosen);
    }

    @Test
    void shouldKeepAnOwnTurnPerTopic() throws Exception {

        Topic first = topic(4);
        Topic second = topic(4);
        PartitionSelector selector = new PartitionSelector();

        assertEquals(0, selector.select(first, NO_PARTITION, NO_KEY));
        assertEquals(1, selector.select(first, NO_PARTITION, NO_KEY));
        assertEquals(0, selector.select(second, NO_PARTITION, NO_KEY));
        assertEquals(2, selector.select(first, NO_PARTITION, NO_KEY));
    }

    @Test
    void shouldAlwaysChooseTheOnlyPartition() throws Exception {

        Topic topic = topic(1);
        PartitionSelector selector = new PartitionSelector();

        for (int i = 0; i < 100; i++) {
            assertEquals(0, selector.select(topic, NO_PARTITION, NO_KEY));
        }
    }

    @Test
    void shouldNeverLeaveTheTopicOverManyTurns() throws Exception {

        // The counter holds the next partition, so it never grows
        // towards an overflow, however many requests arrive.
        Topic topic = topic(7);
        PartitionSelector selector = new PartitionSelector();

        for (long i = 0; i < 3_000_000L; i++) {
            int partition = selector.select(topic, NO_PARTITION, NO_KEY);
            if (partition != i % 7) {
                throw new AssertionError("request " + i + " chose " + partition);
            }
        }
    }

    @Test
    void shouldBalanceConcurrentRequestsExactly() throws Exception {

        int threads = 16;
        int perThread = 10_003;
        int partitions = 7;
        Topic topic = topic(partitions);
        PartitionSelector selector = new PartitionSelector();
        AtomicIntegerArray counts = new AtomicIntegerArray(partitions);

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<?>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        counts.incrementAndGet(selector.select(topic, NO_PARTITION, NO_KEY));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> result : results) {
                result.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        int total = threads * perThread;
        int min = Integer.MAX_VALUE;
        int max = 0;
        int sum = 0;
        for (int i = 0; i < partitions; i++) {
            min = Math.min(min, counts.get(i));
            max = Math.max(max, counts.get(i));
            sum += counts.get(i);
        }

        assertEquals(total, sum);
        assertTrue(max - min <= 1, "min " + min + " max " + max);
        assertEquals(total % partitions, selector.select(topic, NO_PARTITION, NO_KEY),
                "The next turn continues after the last concurrent one");
    }

    // ========================================================
    // Explicit partition
    // ========================================================

    @Test
    void shouldPreferTheNamedPartitionOverTheKey() throws Exception {

        Topic topic = topic(8);
        PartitionSelector selector = new PartitionSelector();
        Optional<byte[]> key = key("customer-1");
        int keyed = selector.select(topic, NO_PARTITION, key);
        int named = (keyed + 3) % 8;

        assertEquals(named, selector.select(topic, OptionalInt.of(named), key));
        assertEquals(5, selector.select(topic, OptionalInt.of(5), NO_KEY));
    }

    @Test
    void shouldNotAdvanceTheTurnForKeyedOrNamedRequests() throws Exception {

        Topic topic = topic(4);
        PartitionSelector selector = new PartitionSelector();

        assertEquals(0, selector.select(topic, NO_PARTITION, NO_KEY));
        selector.select(topic, OptionalInt.of(3), NO_KEY);
        selector.select(topic, NO_PARTITION, key("customer-1"));
        assertEquals(1, selector.select(topic, NO_PARTITION, NO_KEY));
    }

    @Test
    void shouldAcceptEveryPartitionOfTheTopic() throws Exception {

        Topic topic = topic(32);

        for (int partition = 0; partition < 32; partition++) {
            assertEquals(partition, new PartitionSelector().select(topic, OptionalInt.of(partition), NO_KEY));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 5, 32, Integer.MAX_VALUE})
    void shouldAnswerAPartitionBeyondTheTopic(int partition) {
        assertEquals(TopicException.Reason.PARTITION_NOT_FOUND, refused(topic(4), partition));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -4, Integer.MIN_VALUE})
    void shouldRejectANegativePartition(int partition) {
        assertEquals(TopicException.Reason.INVALID_PARTITION, refused(topic(4), partition));
    }

    @Test
    void shouldRequireItsArguments() {

        PartitionSelector selector = new PartitionSelector();
        Topic topic = topic(2);

        assertThrows(NullPointerException.class, () -> selector.select(null, NO_PARTITION, NO_KEY));
        assertThrows(NullPointerException.class, () -> selector.select(topic, null, NO_KEY));
        assertThrows(NullPointerException.class, () -> selector.select(topic, NO_PARTITION, null));
        assertThrows(NullPointerException.class, () -> PartitionSelector.partitionOfKey(null, 2));
    }
}
