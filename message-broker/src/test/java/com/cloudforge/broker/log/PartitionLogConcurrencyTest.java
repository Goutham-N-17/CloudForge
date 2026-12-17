package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Producers appending to the same partitions at once: every record
 * gets exactly one offset, offsets have no gap, and a restart reads
 * every acknowledged record back.
 */
class PartitionLogConcurrencyTest {

    private static final int PRODUCERS = 8;

    @TempDir
    Path temporary;

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private record Ack(int producer, int sequence, int partition, long offset) {
    }

    private PartitionLog open(int partition, SyncPolicy sync) throws Exception {
        Path directory = Files.createDirectories(temporary.resolve(Integer.toString(partition)));
        Path file = directory.resolve(PartitionLog.FILE_NAME);
        if (!Files.exists(file)) {
            Files.createFile(file);
        }
        return PartitionLog.open(file, "load/" + partition, BrokerLimits.DEFAULTS, sync, Clock.systemUTC(), logs::add);
    }

    private static RecordInput record(int producer, int sequence) {
        return new RecordInput(Optional.of("p" + producer + "-" + sequence),
                Optional.of(("producer-" + producer).getBytes(StandardCharsets.UTF_8)),
                ("{\"producer\":" + producer + ",\"sequence\":" + sequence + "}").getBytes(StandardCharsets.UTF_8));
    }

    @ParameterizedTest(name = "{0} partitions, {1} records per producer, sync {2}")
    @CsvSource({
            "1, 2000, OS",
            "4, 2000, OS",
            "1, 250, ALWAYS",
            "4, 250, ALWAYS"
    })
    void shouldGiveEveryRecordOneOffsetWithoutGaps(int partitions, int perProducer, SyncPolicy sync)
            throws Exception {

        PartitionLog[] partitionLogs = new PartitionLog[partitions];
        for (int partition = 0; partition < partitions; partition++) {
            partitionLogs[partition] = open(partition, sync);
        }

        ExecutorService executor = Executors.newFixedThreadPool(PRODUCERS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<Ack>>> futures = new ArrayList<>();

        try {
            for (int producer = 0; producer < PRODUCERS; producer++) {
                int id = producer;
                futures.add(executor.submit(() -> {
                    start.await();
                    List<Ack> acks = new ArrayList<>();
                    for (int sequence = 0; sequence < perProducer; sequence++) {
                        int partition = (id + sequence) % partitions;
                        PartitionLog.Appended appended =
                                partitionLogs[partition].append(List.of(record(id, sequence)));
                        assertEquals(1, appended.count());
                        acks.add(new Ack(id, sequence, partition, appended.baseOffset()));
                    }
                    return acks;
                }));
            }

            start.countDown();

            List<Ack> acks = new ArrayList<>();
            for (Future<List<Ack>> future : futures) {
                acks.addAll(future.get(120, TimeUnit.SECONDS));
            }

            assertEquals(PRODUCERS * perProducer, acks.size());

            for (PartitionLog log : partitionLogs) {
                log.close();
            }

            // Every acknowledged record is read back after a restart at its offset.
            Map<Integer, List<Record>> stored = new HashMap<>();
            long total = 0;

            for (int partition = 0; partition < partitions; partition++) {
                PartitionLog restarted = open(partition, sync);
                List<Record> records = restarted.readCommitted();
                stored.put(partition, records);
                total += records.size();

                assertEquals(records.size(), restarted.end().nextOffset());
                for (int offset = 0; offset < records.size(); offset++) {
                    assertEquals(offset, records.get(offset).offset());
                }
                restarted.close();
            }

            assertEquals(PRODUCERS * perProducer, total);

            long[] lastOffset = new long[PRODUCERS * partitions];
            java.util.Arrays.fill(lastOffset, -1);

            for (Ack ack : acks) {
                Record record = stored.get(ack.partition()).get((int) ack.offset());
                assertTrue(record.holds(record(ack.producer(), ack.sequence())), ack.toString());

                // One producer's records keep their order within a partition.
                int slot = ack.producer() * partitions + ack.partition();
                assertTrue(ack.offset() > lastOffset[slot], ack.toString());
                lastOffset[slot] = ack.offset();
            }

            assertTrue(logs.isEmpty(), logs.toString());

        } finally {
            executor.shutdownNow();
            for (PartitionLog log : partitionLogs) {
                log.close();
            }
        }
    }

    @Test
    void shouldKeepBatchesContiguousUnderConcurrency() throws Exception {

        PartitionLog log = open(0, SyncPolicy.OS);
        ExecutorService executor = Executors.newFixedThreadPool(PRODUCERS);
        List<Future<List<PartitionLog.Appended>>> futures = new ArrayList<>();

        try {
            for (int producer = 0; producer < PRODUCERS; producer++) {
                int id = producer;
                futures.add(executor.submit(() -> {
                    List<PartitionLog.Appended> appended = new ArrayList<>();
                    for (int batch = 0; batch < 50; batch++) {
                        List<RecordInput> records = new ArrayList<>();
                        for (int i = 0; i < 1 + (batch % 10); i++) {
                            records.add(record(id, batch * 100 + i));
                        }
                        appended.add(log.append(records));
                    }
                    return appended;
                }));
            }

            List<PartitionLog.Appended> all = new ArrayList<>();
            for (Future<List<PartitionLog.Appended>> future : futures) {
                all.addAll(future.get(120, TimeUnit.SECONDS));
            }

            all.sort((a, b) -> Long.compare(a.baseOffset(), b.baseOffset()));
            long next = 0;
            for (PartitionLog.Appended appended : all) {
                assertEquals(next, appended.baseOffset());
                next += appended.count();
            }

            assertEquals(next, log.end().nextOffset());

            List<Record> stored = log.readCommitted();
            for (PartitionLog.Appended appended : all) {
                String first = stored.get((int) appended.baseOffset()).eventId().orElseThrow();
                for (int i = 1; i < appended.count(); i++) {
                    String eventId = stored.get((int) appended.baseOffset() + i).eventId().orElseThrow();
                    assertEquals(first.substring(0, first.indexOf('-')), eventId.substring(0, eventId.indexOf('-')));
                }
            }
        } finally {
            executor.shutdownNow();
            log.close();
        }
    }
}
