package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.LogTestAccess;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.log.Record;
import com.cloudforge.broker.log.RecordAppender;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.partition.PartitionSelector;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class RecordResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T09:00:00.123Z"), ZoneOffset.UTC);
    private static final Base64.Encoder BASE64 = Base64.getEncoder();

    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String BILLING_TOKEN = "billing-token-for-tests";
    private static final String SHIPPING_TOKEN = "shipping-token-for-tests";

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");
    private static final ResourceName INVOICES = new ResourceName("invoices");

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(BILLING, TokenHash.of(BILLING_TOKEN), SHIPPING, TokenHash.of(SHIPPING_TOKEN)));

    /** Small limits so the size rules can be reached: values 512, keys 16, 5 records and 1024 bytes a batch. */
    private static final BrokerLimits LIMITS = limits();

    private static final String RECORDS = "/api/v1/topics/invoices/records";

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final List<String> logs = new CopyOnWriteArrayList<>();

    private StorageRoot storage;
    private TopicRegistry registry;
    private PartitionLogs partitionLogs;
    private BrokerServer server;
    private Topic invoices;

    private static BrokerLimits limits() {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(512, 16, 5, 1024, d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(),
                BrokerLimits.MIB, 0, d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    @BeforeEach
    void start() throws Exception {
        storage = StorageRoot.open(temporary.resolve("data"));
        registry = TopicRegistry.open(storage, LIMITS, Set.of(BILLING, SHIPPING), CLOCK, logs::add);
        invoices = registry.create(INVOICES, 4, BILLING).topic();
        partitionLogs = PartitionLogs.open(registry, LIMITS, SyncPolicy.ALWAYS, CLOCK, logs::add);
        startServer(partitionLogs);
    }

    private void startServer(RecordAppender appender) throws IOException {
        if (server != null) {
            server.close();
        }
        ErrorResponses errors = new ErrorResponses(CLOCK);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 32, AUTHENTICATOR,
                new BrokerApi(List.of(new TopicResource(registry, errors),
                        new RecordResource(registry, new PartitionSelector(), appender, LIMITS, errors))),
                errors, logs::add, Duration.ZERO);
    }

    @AfterEach
    void stop() {
        server.close();
        partitionLogs.close();
        storage.close();
    }

    // ========================================================
    // Helpers
    // ========================================================

    private URI uri(String target) {
        return URI.create("http://127.0.0.1:" + server.address().getPort() + target);
    }

    private HttpRequest request(String target, String token, String contentType, String body) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(target))
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        return builder.build();
    }

    private HttpResponse<String> post(String target, String token, String contentType, String body) throws Exception {
        return client.send(request(target, token, contentType, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> publish(String body) throws Exception {
        return post(RECORDS, BILLING_TOKEN, "application/json", body);
    }

    private static String b64(String text) {
        return BASE64.encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String b64(byte[] bytes) {
        return BASE64.encodeToString(bytes);
    }

    private static JsonNode body(HttpResponse<String> response) throws IOException {
        return JSON.readTree(response.body());
    }

    private static void assertError(HttpResponse<String> response, BrokerError error) throws IOException {
        assertEquals(error.status(), response.statusCode(), response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        JsonNode body = body(response);
        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size(), "The error never echoes the request");
    }

    private void assertAcknowledged(HttpResponse<String> response, int partition, long baseOffset, int count)
            throws IOException {
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        JsonNode body = body(response);
        assertEquals("invoices", body.get("topic").asText());
        assertEquals(partition, body.get("partition").asInt());
        assertEquals(baseOffset, body.get("baseOffset").asLong());
        assertEquals(baseOffset + count - 1, body.get("lastOffset").asLong());
        assertEquals(count, body.get("count").asInt());
        assertEquals("2026-12-18T09:00:00.123Z", body.get("timestamp").asText());
        assertEquals(6, body.size());
    }

    private List<Record> stored(int partition) throws Exception {
        return LogTestAccess.records(partitionLogs.log(invoices, partition));
    }

    private long storedTotal() throws Exception {
        long total = 0;
        for (int partition = 0; partition < 4; partition++) {
            total += partitionLogs.log(invoices, partition).end().nextOffset();
        }
        return total;
    }

    // ========================================================
    // Publish path
    // ========================================================

    @Test
    void shouldStoreARecordWithEveryFieldAndAcknowledgeIt() throws Exception {

        HttpResponse<String> response = publish("{\"partition\":2,\"records\":[{\"eventId\":\"order-17\","
                + "\"key\":\"" + b64("customer-4") + "\",\"value\":\"" + b64("{\"total\":42}") + "\"}]}");

        assertAcknowledged(response, 2, 0, 1);

        Record record = stored(2).get(0);
        assertEquals(0, record.offset());
        assertEquals(Optional.of("order-17"), record.eventId());
        assertArrayEquals("customer-4".getBytes(StandardCharsets.UTF_8), record.key().orElseThrow());
        assertArrayEquals("{\"total\":42}".getBytes(StandardCharsets.UTF_8), record.value());
        assertEquals(CLOCK.millis(), record.timestamp());
    }

    @Test
    void shouldKeepBinaryValuesExactly() throws Exception {

        byte[] value = new byte[256];
        for (int i = 0; i < value.length; i++) {
            value[i] = (byte) i;
        }
        byte[] key = {0, (byte) 0xff, '"', '\\', '\n'};

        assertAcknowledged(publish("{\"partition\":0,\"records\":[{\"key\":\"" + b64(key) + "\",\"value\":\""
                + b64(value) + "\"},{\"value\":\"\"}]}"), 0, 0, 2);

        assertArrayEquals(value, stored(0).get(0).value());
        assertArrayEquals(key, stored(0).get(0).key().orElseThrow());
        assertArrayEquals(new byte[0], stored(0).get(1).value());
        assertEquals(Optional.empty(), stored(0).get(1).key());
        assertEquals(Optional.empty(), stored(0).get(1).eventId());
    }

    @Test
    void shouldGiveTheRecordsOfRequestsConsecutiveOffsets() throws Exception {

        String five = "{\"partition\":1,\"records\":[" + "{\"value\":\"YQ==\"},".repeat(4) + "{\"value\":\"Yg==\"}]}";

        assertAcknowledged(publish(five), 1, 0, 5);
        assertAcknowledged(publish(five), 1, 5, 5);
        assertAcknowledged(publish("{\"partition\":1,\"records\":[{\"value\":\"Yw==\"}]}"), 1, 10, 1);

        List<Record> records = stored(1);
        assertEquals(11, records.size());
        assertArrayEquals("c".getBytes(StandardCharsets.UTF_8), records.get(10).value());
    }

    @Test
    void shouldSendUnkeyedRequestsToThePartitionsInTurn() throws Exception {

        List<Integer> partitions = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            partitions.add(body(publish("{\"records\":[{\"value\":\"YQ==\"},{\"value\":\"Yg==\"}]}"))
                    .get("partition").asInt());
        }

        assertEquals(List.of(0, 1, 2, 3, 0, 1, 2, 3), partitions);
        for (int partition = 0; partition < 4; partition++) {
            assertEquals(4, stored(partition).size());
        }
    }

    @Test
    void shouldSendAKeyToItsPartitionEveryTime() throws Exception {

        byte[] key = "customer-4".getBytes(StandardCharsets.UTF_8);
        int expected = PartitionSelector.partitionOfKey(key, 4);
        String request = "{\"records\":[{\"key\":\"" + b64(key) + "\",\"value\":\"YQ==\"},{\"key\":\"" + b64(key)
                + "\",\"value\":\"Yg==\"}]}";

        assertAcknowledged(publish(request), expected, 0, 2);
        assertAcknowledged(publish(request), expected, 2, 2);
        assertEquals(4, stored(expected).size());
    }

    @Test
    void shouldLetANamedPartitionWinOverTheKey() throws Exception {

        byte[] key = "customer-4".getBytes(StandardCharsets.UTF_8);
        int other = (PartitionSelector.partitionOfKey(key, 4) + 1) % 4;

        assertAcknowledged(publish("{\"partition\":" + other + ",\"records\":[{\"key\":\"" + b64(key)
                + "\",\"value\":\"YQ==\"},{\"key\":\"" + b64("other") + "\",\"value\":\"Yg==\"},{\"value\":\"Yw==\"}]}"),
                other, 0, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"records\":[{\"key\":\"YQ==\",\"value\":\"YQ==\"},{\"key\":\"Yg==\",\"value\":\"YQ==\"}]}",
            "{\"records\":[{\"key\":\"YQ==\",\"value\":\"YQ==\"},{\"value\":\"YQ==\"}]}",
            "{\"records\":[{\"value\":\"YQ==\"},{\"key\":\"YQ==\",\"value\":\"YQ==\"}]}"})
    void shouldRefuseDifferentKeysWithoutANamedPartition(String request) throws Exception {
        assertError(publish(request), BrokerError.INVALID_REQUEST);
        assertEquals(0, storedTotal());
    }

    // ========================================================
    // Principals
    // ========================================================

    @Test
    void shouldLetOnlyTheOwnerPublish() throws Exception {

        String request = "{\"records\":[{\"value\":\"YQ==\"}]}";

        assertError(post(RECORDS, ADMIN_TOKEN, "application/json", request), BrokerError.FORBIDDEN);
        assertError(post(RECORDS, SHIPPING_TOKEN, "application/json", request), BrokerError.TOPIC_NOT_FOUND);
        assertError(post(RECORDS, "wrong-token", "application/json", request), BrokerError.UNAUTHORIZED);
        assertError(post("/api/v1/topics/refunds/records", BILLING_TOKEN, "application/json", request),
                BrokerError.TOPIC_NOT_FOUND);
        assertEquals(0, storedTotal());
    }

    @Test
    void shouldCheckTheTopicBeforeReadingTheBody() throws Exception {

        // Neither the content type nor the body of a foreign topic is looked at.
        assertError(post(RECORDS, SHIPPING_TOKEN, "text/plain", "not json"), BrokerError.TOPIC_NOT_FOUND);
        assertError(post(RECORDS, ADMIN_TOKEN, "text/plain", "not json"), BrokerError.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/topics/In-voices/records", "/api/v1/topics/-x/records"})
    void shouldRefuseInvalidTopicNames(String target) throws Exception {
        assertError(post(target, BILLING_TOKEN, "application/json", "{\"records\":[{\"value\":\"\"}]}"),
                BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldAllowOnlyPostWithoutAQuery() throws Exception {

        HttpResponse<String> get = client.send(HttpRequest.newBuilder(uri(RECORDS))
                .header("Authorization", "Bearer " + BILLING_TOKEN).GET().build(), HttpResponse.BodyHandlers.ofString());

        assertError(get, BrokerError.METHOD_NOT_ALLOWED);
        assertEquals("POST", get.headers().firstValue("Allow").orElseThrow());
        assertError(post(RECORDS + "?partition=1", BILLING_TOKEN, "application/json",
                "{\"records\":[{\"value\":\"YQ==\"}]}"), BrokerError.INVALID_REQUEST);
        assertEquals(0, storedTotal());
    }

    @Test
    void shouldLeaveOtherPathsToOtherResources() throws Exception {
        assertError(post("/api/v1/topics/invoices/records/extra", BILLING_TOKEN, "application/json", "{}"),
                BrokerError.NOT_FOUND);
        assertError(post("/api/v1/topics/invoices/messages", BILLING_TOKEN, "application/json", "{}"),
                BrokerError.NOT_FOUND);
    }

    // ========================================================
    // Validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "[]",
            "{\"records\":[{\"value\":\"YQ==\"}]} {}",
            "{\"records\":[{\"value\":\"YQ==\"}],\"records\":[]}",
            "{}",
            "{\"records\":[]}",
            "{\"records\":{}}",
            "{\"records\":[1]}",
            "{\"records\":[{\"value\":\"YQ==\"}],\"key\":\"YQ==\"}",
            "{\"records\":[{}]}",
            "{\"records\":[{\"value\":null}]}",
            "{\"records\":[{\"value\":7}]}",
            "{\"records\":[{\"value\":\"YQ==\",\"headers\":{}}]}",
            "{\"records\":[{\"value\":\"YQ\"}]}",
            "{\"records\":[{\"value\":\"YR==\"}]}",
            "{\"records\":[{\"value\":\"Y Q==\"}]}",
            "{\"records\":[{\"value\":\"YQ==YQ==\"}]}",
            "{\"records\":[{\"value\":\"Y-8_\"}]}",
            "{\"records\":[{\"value\":\"YQ==\",\"key\":7}]}",
            "{\"records\":[{\"value\":\"YQ==\",\"eventId\":\"\"}]}",
            "{\"records\":[{\"value\":\"YQ==\",\"eventId\":\"order 17\"}]}",
            "{\"records\":[{\"value\":\"YQ==\",\"eventId\":17}]}",
            "{\"partition\":\"1\",\"records\":[{\"value\":\"YQ==\"}]}",
            "{\"partition\":1.5,\"records\":[{\"value\":\"YQ==\"}]}",
            "{\"partition\":null,\"records\":[{\"value\":\"YQ==\"}]}",
            "{\"partition\":1099511627776,\"records\":[{\"value\":\"YQ==\"}]}",
            "{\"partition\":-1,\"records\":[{\"value\":\"YQ==\"}]}"})
    void shouldRefuseInvalidRequestsWithoutAppending(String request) throws Exception {
        assertError(publish(request), BrokerError.INVALID_REQUEST);
        assertEquals(0, storedTotal());
    }

    @Test
    void shouldRefuseMoreRecordsThanTheBatchLimit() throws Exception {
        assertError(publish("{\"records\":[" + "{\"value\":\"YQ==\"},".repeat(5) + "{\"value\":\"YQ==\"}]}"),
                BrokerError.INVALID_REQUEST);
        assertAcknowledged(publish("{\"partition\":0,\"records\":[" + "{\"value\":\"YQ==\"},".repeat(4)
                + "{\"value\":\"YQ==\"}]}"), 0, 0, 5);
    }

    @Test
    void shouldRefuseALongEventId() throws Exception {
        assertError(publish("{\"records\":[{\"value\":\"YQ==\",\"eventId\":\"" + "x".repeat(129) + "\"}]}"),
                BrokerError.INVALID_REQUEST);
        assertAcknowledged(publish("{\"partition\":3,\"records\":[{\"value\":\"YQ==\",\"eventId\":\""
                + "x".repeat(128) + "\"}]}"), 3, 0, 1);
    }

    @Test
    void shouldRefuseAPartitionOutsideTheTopic() throws Exception {
        assertError(publish("{\"partition\":4,\"records\":[{\"value\":\"YQ==\"}]}"), BrokerError.PARTITION_NOT_FOUND);
        assertEquals(0, storedTotal());
    }

    @Test
    void shouldRequireJson() throws Exception {
        assertError(post(RECORDS, BILLING_TOKEN, null, "{\"records\":[{\"value\":\"YQ==\"}]}"),
                BrokerError.UNSUPPORTED_MEDIA_TYPE);
        assertError(post(RECORDS, BILLING_TOKEN, "text/plain", "{\"records\":[{\"value\":\"YQ==\"}]}"),
                BrokerError.UNSUPPORTED_MEDIA_TYPE);
        assertEquals(0, storedTotal());
    }

    // ========================================================
    // Sizes
    // ========================================================

    @Test
    void shouldRefuseOversizedValuesAndKeys() throws Exception {

        assertError(publish("{\"records\":[{\"value\":\"" + b64(new byte[513]) + "\"}]}"),
                BrokerError.PAYLOAD_TOO_LARGE);
        assertError(publish("{\"records\":[{\"key\":\"" + b64(new byte[17]) + "\",\"value\":\"YQ==\"}]}"),
                BrokerError.PAYLOAD_TOO_LARGE);
        assertEquals(0, storedTotal());

        assertAcknowledged(publish("{\"partition\":0,\"records\":[{\"key\":\"" + b64(new byte[16])
                + "\",\"value\":\"" + b64(new byte[512]) + "\"}]}"), 0, 0, 1);
    }

    @Test
    void shouldRefuseABatchOverTheByteLimit() throws Exception {

        String record = "{\"value\":\"" + b64(new byte[300]) + "\"}";

        assertError(publish("{\"records\":[" + record + "," + record + "," + record + "," + record + "]}"),
                BrokerError.PAYLOAD_TOO_LARGE);
        assertEquals(0, storedTotal());

        assertAcknowledged(publish("{\"partition\":0,\"records\":[" + record + "," + record + "," + record + "]}"),
                0, 0, 3);
    }

    @Test
    void shouldRefuseABodyOverTheRequestLimitBeforeReadingIt() throws Exception {

        int limit = RecordResource.maxRequestBytes(LIMITS);
        String padding = " ".repeat(limit);

        assertError(publish("{\"records\":[{\"value\":\"YQ==\"}]}" + padding), BrokerError.PAYLOAD_TOO_LARGE);
        assertEquals(0, storedTotal());
    }

    @Test
    void shouldSizeTheRequestLimitFromTheBatchLimit() {

        // 4 Base64 characters for every 3 bytes, 512 bytes per record and 4096 for the request.
        assertEquals(4 * 342 + 5 * 512 + 4096, RecordResource.maxRequestBytes(LIMITS));
        assertEquals(4 * ((4 * 1_048_576 + 2) / 3) + 100 * 512 + 4096,
                RecordResource.maxRequestBytes(BrokerLimits.DEFAULTS));
    }

    // ========================================================
    // Failures of the append
    // ========================================================

    @ParameterizedTest
    @EnumSource(LogException.Reason.class)
    void shouldMapEveryRefusedAppend(LogException.Reason reason) throws Exception {

        startServer((topic, partition, records) -> {
            throw new LogException(reason);
        });

        BrokerError expected = switch (reason) {
            case INVALID_BATCH -> BrokerError.INVALID_REQUEST;
            case TOO_LARGE -> BrokerError.PAYLOAD_TOO_LARGE;
            case STORAGE_FULL -> BrokerError.STORAGE_FULL;
            case UNAVAILABLE -> BrokerError.PARTITION_UNAVAILABLE;
            case OFFSET_OUT_OF_RANGE -> BrokerError.OFFSET_OUT_OF_RANGE;
        };

        HttpResponse<String> response = publish("{\"records\":[{\"value\":\"YQ==\"}]}");

        assertError(response, expected);
        assertFalse(response.body().contains(temporary.toString()));
    }

    @Test
    void shouldAnswerUnavailableForAFencedPartition() throws Exception {

        // A closed channel makes the next write fail, as a failing device would.
        partitionLogs.log(invoices, 1).close();

        assertError(publish("{\"partition\":1,\"records\":[{\"value\":\"YQ==\"}]}"), BrokerError.PARTITION_UNAVAILABLE);
        assertError(publish("{\"partition\":1,\"records\":[{\"value\":\"YQ==\"}]}"), BrokerError.PARTITION_UNAVAILABLE);
        assertAcknowledged(publish("{\"partition\":2,\"records\":[{\"value\":\"YQ==\"}]}"), 2, 0, 1);
        assertEquals(1, partitionLogs.unavailableCount());
    }

    @Test
    void shouldAnswerOnlyAfterTheAppendReturns() throws Exception {

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch durable = new CountDownLatch(1);
        AtomicReference<Integer> partitionSeen = new AtomicReference<>();

        startServer((topic, partition, records) -> {
            partitionSeen.set(partition);
            entered.countDown();
            try {
                // Stands for the force of the sync policy always.
                durable.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            return partitionLogs.append(topic, partition, records);
        });

        CompletableFuture<HttpResponse<String>> response = client.sendAsync(
                request(RECORDS, BILLING_TOKEN, "application/json", "{\"partition\":3,\"records\":[{\"value\":\"YQ==\"}]}"),
                HttpResponse.BodyHandlers.ofString());

        assertTrue(entered.await(10, TimeUnit.SECONDS));
        Thread.sleep(300);
        assertFalse(response.isDone(), "No answer before the durability point");

        durable.countDown();

        assertAcknowledged(response.get(10, TimeUnit.SECONDS), 3, 0, 1);
        assertEquals(3, partitionSeen.get());
    }

    // ========================================================
    // Concurrency
    // ========================================================

    @Test
    void shouldMapEveryAcknowledgementToExactlyOneStoredRecord() throws Exception {

        int producers = 8;
        int requests = 40;
        ExecutorService executor = Executors.newFixedThreadPool(producers);
        List<Future<List<JsonNode>>> futures = new ArrayList<>();

        try {
            for (int producer = 0; producer < producers; producer++) {
                int id = producer;
                futures.add(executor.submit(() -> {
                    List<JsonNode> answers = new ArrayList<>();
                    for (int n = 0; n < requests; n++) {
                        String eventId = "p" + id + "-" + n;
                        HttpResponse<String> response = publish("{\"records\":[{\"eventId\":\"" + eventId
                                + "\",\"value\":\"" + b64(eventId) + "\"}]}");
                        assertEquals(200, response.statusCode(), response.body());
                        JsonNode answer = body(response);
                        ((com.fasterxml.jackson.databind.node.ObjectNode) answer).put("eventId", eventId);
                        answers.add(answer);
                    }
                    return answers;
                }));
            }

            Set<String> positions = new HashSet<>();
            int acknowledged = 0;

            for (Future<List<JsonNode>> future : futures) {
                for (JsonNode answer : future.get(60, TimeUnit.SECONDS)) {
                    int partition = answer.get("partition").asInt();
                    long offset = answer.get("baseOffset").asLong();

                    assertTrue(positions.add(partition + "/" + offset), "One record per position");
                    Record record = stored(partition).get((int) offset);
                    assertEquals(answer.get("eventId").asText(), record.eventId().orElseThrow());
                    acknowledged++;
                }
            }

            assertEquals(producers * requests, acknowledged);
            assertEquals(acknowledged, storedTotal(), "No record without an acknowledgement");

            for (int partition = 0; partition < 4; partition++) {
                List<Record> records = stored(partition);
                for (int offset = 0; offset < records.size(); offset++) {
                    assertEquals(offset, records.get(offset).offset());
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldRequireItsArguments() {

        ErrorResponses errors = new ErrorResponses(CLOCK);
        PartitionSelector selector = new PartitionSelector();

        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new RecordResource(null, selector, partitionLogs, LIMITS, errors));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new RecordResource(registry, null, partitionLogs, LIMITS, errors));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new RecordResource(registry, selector, null, LIMITS, errors));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new RecordResource(registry, selector, partitionLogs, null, errors));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> new RecordResource(registry, selector, partitionLogs, LIMITS, null));
    }
}
