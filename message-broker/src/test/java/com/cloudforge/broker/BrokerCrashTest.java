package com.cloudforge.broker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stops the real broker process while clients publish and commit, and
 * lets the operating system refuse its writes. What was acknowledged
 * must be there afterwards, at the offset that was answered.
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
class BrokerCrashTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final int PARTITIONS = 2;
    private static final int PRODUCERS = 3;
    private static final int KILLS = 20;

    /** Acknowledged records of one run before the broker is stopped. */
    private static final int RECORDS_PER_RUN = 20;

    private static final String VALUE = "YQ==";

    @TempDir
    Path temporary;

    private record Ack(int partition, long offset, String eventId) {
    }

    /** What clients were told, over all runs of the broker. */
    private final ConcurrentLinkedQueue<Ack> acknowledged = new ConcurrentLinkedQueue<>();
    private final AtomicLong acknowledgedCommit = new AtomicLong();

    /** Producers and one committing consumer that run until the broker is gone. */
    private final class Load implements AutoCloseable {

        private final ExecutorService executor = Executors.newFixedThreadPool(PRODUCERS + 1);
        private final List<Future<?>> clients = new ArrayList<>();
        private final int before = acknowledged.size();

        Load(BrokerProcess broker, int run) {
            for (int producer = 0; producer < PRODUCERS; producer++) {
                int id = producer;
                clients.add(executor.submit(() -> produce(broker, run, id)));
            }
            clients.add(executor.submit(() -> commit(broker)));
        }

        void await(int records) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
            while (acknowledged.size() - before < records && System.nanoTime() < deadline) {
                Thread.sleep(2);
            }
            assertTrue(acknowledged.size() - before >= records, "Too few records were acknowledged");
        }

        /** Waits for the clients, which end when the broker no longer answers. */
        void join() throws Exception {
            for (Future<?> client : clients) {
                client.get(60, TimeUnit.SECONDS);
            }
        }

        @Override
        public void close() {
            executor.shutdownNow();
        }
    }

    private Void produce(BrokerProcess broker, int run, int producer) throws Exception {

        for (int sequence = 0; ; sequence++) {

            String eventId = run + "-" + producer + "-" + sequence;
            int partition = (producer + sequence) % PARTITIONS;
            HttpResponse<String> answer;

            try {
                answer = broker.publish(partition, eventId, VALUE);
            } catch (IOException exception) {
                // Without an answer the record may or may not be stored; it is not sent again.
                return null;
            }

            assertEquals(200, answer.statusCode(), answer.body());
            JsonNode body = JSON.readTree(answer.body());
            assertEquals(partition, body.get("partition").asInt());
            acknowledged.add(new Ack(partition, body.get("baseOffset").asLong(), eventId));
        }
    }

    /** Commits the end of partition 0 again and again and remembers the last commit that was answered. */
    private Void commit(BrokerProcess broker) throws Exception {

        while (true) {
            try {
                long end = JSON.readTree(broker.get("/api/v1/topics/orders/partitions/0/records?offset=0&maxRecords=1")
                        .body()).get("logEndOffset").asLong();
                HttpResponse<String> answer = broker.post("/api/v1/groups/readers/offsets",
                        BrokerProcess.CLIENT_TOKEN,
                        "{\"topic\":\"orders\",\"offsets\":[{\"partition\":0,\"offset\":" + end + "}]}");
                assertEquals(200, answer.statusCode(), answer.body());
                acknowledgedCommit.set(end);
            } catch (IOException exception) {
                return null;
            }
        }
    }

    private static List<JsonNode> readAll(BrokerProcess broker, int partition) throws Exception {

        List<JsonNode> records = new ArrayList<>();
        long offset = 0;

        while (true) {
            HttpResponse<String> answer = broker.get("/api/v1/topics/orders/partitions/" + partition
                    + "/records?offset=" + offset);
            assertEquals(200, answer.statusCode(), answer.body());
            JsonNode body = JSON.readTree(answer.body());
            body.get("records").forEach(records::add);
            if (body.get("nextOffset").asLong() == offset) {
                assertEquals(offset, body.get("logEndOffset").asLong());
                return records;
            }
            offset = body.get("nextOffset").asLong();
        }
    }

    /**
     * Compares the broker with everything clients were told so far.
     *
     * @param mostUnanswered the requests that can have been stored
     *                       without an answer
     */
    private void assertNothingLost(BrokerProcess broker, int mostUnanswered) throws Exception {

        List<List<JsonNode>> stored = new ArrayList<>();
        Set<String> eventIds = new HashSet<>();
        int total = 0;

        for (int partition = 0; partition < PARTITIONS; partition++) {
            List<JsonNode> records = readAll(broker, partition);
            for (int offset = 0; offset < records.size(); offset++) {
                assertEquals(offset, records.get(offset).get("offset").asLong(), "Offsets without gaps");
                assertEquals(VALUE, records.get(offset).get("value").asText());
                assertTrue(eventIds.add(records.get(offset).get("eventId").asText()), "Stored once");
            }
            stored.add(records);
            total += records.size();
        }

        for (Ack ack : acknowledged) {
            List<JsonNode> records = stored.get(ack.partition());
            assertTrue(ack.offset() < records.size(), "Lost: " + ack);
            assertEquals(ack.eventId(), records.get((int) ack.offset()).get("eventId").asText());
        }

        int unanswered = total - acknowledged.size();
        assertTrue(unanswered >= 0 && unanswered <= mostUnanswered, "Stored without an answer: " + unanswered);

        JsonNode offsets = JSON.readTree(broker.get("/api/v1/groups/readers/offsets?topic=orders").body())
                .get("offsets");
        long committed = offsets.isEmpty() ? 0 : offsets.get(0).get("offset").asLong();
        assertTrue(committed >= acknowledgedCommit.get(),
                "Committed " + committed + " after an answered commit of " + acknowledgedCommit.get());
        assertTrue(committed <= stored.get(0).size(), "Never beyond the log end");
    }

    @Test
    void shouldKeepEverythingAcknowledgedThroughTwentyKills() throws Exception {

        for (int run = 0; run < KILLS; run++) {
            try (BrokerProcess broker = BrokerProcess.start(temporary)) {

                if (run == 0) {
                    broker.createOrders(PARTITIONS);
                } else {
                    assertNothingLost(broker, run * PRODUCERS);
                }

                try (Load load = new Load(broker, run)) {
                    load.await(RECORDS_PER_RUN);
                    // Another moment of the append and commit cycle in every run.
                    TimeUnit.MICROSECONDS.sleep(run * 370L);
                    broker.kill();
                    load.join();
                }
            }
        }

        assertTrue(acknowledged.size() >= KILLS * RECORDS_PER_RUN);
        assertTrue(acknowledgedCommit.get() > 0);

        try (BrokerProcess broker = BrokerProcess.start(temporary)) {
            assertNothingLost(broker, KILLS * PRODUCERS);
            assertFalse(broker.output().contains("quarantined"), broker.output());
        }
    }

    @Test
    void shouldKeepEverythingAcknowledgedWhenStoppedUnderLoad() throws Exception {

        try (BrokerProcess broker = BrokerProcess.start(temporary)) {
            broker.createOrders(PARTITIONS);
            try (Load load = new Load(broker, 0)) {
                load.await(RECORDS_PER_RUN);
                assertEquals(143, broker.terminate());
                load.join();
            }
            assertTrue(broker.output().contains("Broker stopped"), broker.output());
        }

        try (BrokerProcess broker = BrokerProcess.start(temporary)) {
            assertNothingLost(broker, PRODUCERS);
        }
    }

    @Test
    void shouldFenceOnlyThePartitionWhoseWriteTheSystemRefusesAndRecover() throws Exception {

        String mebibyte = Base64.getEncoder().encodeToString(new byte[1024 * 1024]);

        // The operating system refuses to let a file grow beyond 4 MiB: the fourth value is written in part.
        try (BrokerProcess broker = BrokerProcess.start(temporary, List.of(), Map.of(), 4 * 1024)) {

            broker.createOrders(PARTITIONS);
            for (int n = 0; n < 3; n++) {
                assertEquals(200, broker.publish(0, "large-" + n, mebibyte).statusCode());
            }

            HttpResponse<String> refused = broker.publish(0, "large-3", mebibyte);

            assertEquals(503, refused.statusCode(), refused.body());
            assertTrue(refused.body().contains("\"PARTITION_UNAVAILABLE\""), refused.body());
            assertEquals(503, broker.publish(0, "small", VALUE).statusCode(), "Fenced until restart");
            assertEquals(200, broker.publish(1, "other", VALUE).statusCode(), "Other partitions continue");
            assertTrue(broker.output().contains("Partition orders/0 is fenced after a failed write"), broker.output());
            assertEquals("{\"status\":\"DEGRADED\",\"unavailablePartitions\":1}", broker.get("/broker/health").body());
            assertEquals(4L * 1024 * 1024, Files.size(partitionLog(0)), "Part of the fourth record is in the file");

            broker.kill();
        }

        try (BrokerProcess broker = BrokerProcess.start(temporary)) {

            assertEquals("{\"status\":\"UP\"}", broker.get("/broker/health").body());
            HttpResponse<String> next = broker.publish(0, "large-4", VALUE);
            assertEquals(3, JSON.readTree(next.body()).get("baseOffset").asLong(), next.body());

            List<String> stored = new ArrayList<>();
            for (JsonNode record : readAll(broker, 0)) {
                stored.add(record.get("eventId").asText());
            }
            assertEquals(List.of("large-0", "large-1", "large-2", "large-4"), stored);
            assertEquals(1, readAll(broker, 1).size());
        }
    }

    private Path partitionLog(int partition) throws IOException {
        try (var topics = Files.list(temporary.resolve("data").resolve("topics"))) {
            return topics.findFirst().orElseThrow().resolve(Integer.toString(partition)).resolve("partition.log");
        }
    }

    @Test
    void shouldAnswerAgainAfterConnectionsThatNeverFinishTheirHeaders() throws Exception {

        // One permit makes a pool of 17 threads; each unfinished request occupies one.
        List<Socket> unfinished = new ArrayList<>();

        try (BrokerProcess broker = BrokerProcess.start(temporary, List.of("-Dsun.net.httpserver.maxReqTime=3"),
                Map.of("CLOUDFORGE_BROKER_MAX_CONCURRENT_REQUESTS", "1"), 0)) {

            try {
                for (int i = 0; i < 17; i++) {
                    Socket socket = new Socket();
                    unfinished.add(socket);
                    socket.setSoTimeout(30_000);
                    socket.connect(new InetSocketAddress("127.0.0.1", broker.port()), 5_000);
                    socket.getOutputStream().write("GET /broker/health HTTP/1.1\r\nHost: "
                            .getBytes(StandardCharsets.US_ASCII));
                }

                // The sockets stay open; the broker ends them and answers.
                assertEquals(200, broker.get("/broker/health").statusCode());
                for (Socket socket : unfinished) {
                    assertEquals(-1, readOrReset(socket));
                }
            } finally {
                for (Socket socket : unfinished) {
                    socket.close();
                }
            }
        }
    }

    private static int readOrReset(Socket socket) throws IOException {
        try {
            return socket.getInputStream().read();
        } catch (SocketException reset) {
            return -1;
        }
    }
}
