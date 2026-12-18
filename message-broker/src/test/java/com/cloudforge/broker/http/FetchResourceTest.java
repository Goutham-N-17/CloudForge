package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.log.RecordInput;
import com.cloudforge.broker.log.RecordReader;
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
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class FetchResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T09:00:00.123Z"), ZoneOffset.UTC);
    private static final Base64.Encoder BASE64 = Base64.getEncoder();
    private static final Base64.Decoder DECODER = Base64.getDecoder();

    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String BILLING_TOKEN = "billing-token-for-tests";
    private static final String SHIPPING_TOKEN = "shipping-token-for-tests";

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");
    private static final ResourceName INVOICES = new ResourceName("invoices");

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(BILLING, TokenHash.of(BILLING_TOKEN), SHIPPING, TokenHash.of(SHIPPING_TOKEN)));

    /** Small limits: values 512, keys 16, 5 records a batch; fetches of 7 records and 1024 bytes. */
    private static final BrokerLimits LIMITS = limits();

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
                BrokerLimits.MIB, 0, d.maxConcurrentRequests(), 7, 1024);
    }

    @BeforeEach
    void start() throws Exception {
        storage = StorageRoot.open(temporary.resolve("data"));
        registry = TopicRegistry.open(storage, LIMITS, Set.of(BILLING, SHIPPING), CLOCK, logs::add);
        invoices = registry.create(INVOICES, 4, BILLING).topic();
        partitionLogs = PartitionLogs.open(registry, LIMITS, SyncPolicy.ALWAYS, CLOCK, logs::add);
        startServer(partitionLogs);
    }

    private void startServer(RecordReader reader) throws IOException {
        if (server != null) {
            server.close();
        }
        ErrorResponses errors = new ErrorResponses(CLOCK);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 32, AUTHENTICATOR,
                new BrokerApi(List.of(new TopicResource(registry, errors),
                        new RecordResource(registry, new PartitionSelector(), partitionLogs, LIMITS, errors),
                        new FetchResource(registry, reader, LIMITS, errors))),
                errors, logs::add, Duration.ZERO, partitionLogs::unavailableCount);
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

    private HttpResponse<String> get(String target, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(target)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> fetch(int partition, String query) throws Exception {
        return get("/api/v1/topics/invoices/partitions/" + partition + "/records?" + query, BILLING_TOKEN);
    }

    private HttpResponse<String> publish(String body) throws Exception {
        return client.send(HttpRequest.newBuilder(uri("/api/v1/topics/invoices/records"))
                .header("Authorization", "Bearer " + BILLING_TOKEN)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private void append(int partition, String... values) throws LogException {
        List<RecordInput> records = new ArrayList<>();
        for (String value : values) {
            records.add(RecordInput.of(value.getBytes(StandardCharsets.UTF_8)));
        }
        partitionLogs.append(invoices, partition, records);
    }

    private void appendValues(int partition, int count) throws LogException {
        for (int i = 0; i < count; i++) {
            append(partition, "v" + i);
        }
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

    /** Checks the answer shape and returns its records. */
    private static JsonNode fetched(HttpResponse<String> response, int partition, long nextOffset, long logEndOffset)
            throws IOException {
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        JsonNode body = body(response);
        assertEquals(List.of("topic", "partition", "records", "nextOffset", "logEndOffset"), fieldNames(body));
        assertEquals("invoices", body.get("topic").asText());
        assertEquals(partition, body.get("partition").asInt());
        assertEquals(nextOffset, body.get("nextOffset").asLong());
        assertEquals(logEndOffset, body.get("logEndOffset").asLong());
        return body.get("records");
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static List<String> values(JsonNode records) {
        List<String> values = new ArrayList<>();
        records.forEach(r -> values.add(new String(DECODER.decode(r.get("value").asText()), StandardCharsets.UTF_8)));
        return values;
    }

    private static List<Long> offsets(JsonNode records) {
        List<Long> offsets = new ArrayList<>();
        records.forEach(r -> offsets.add(r.get("offset").asLong()));
        return offsets;
    }

    // ========================================================
    // Read semantics
    // ========================================================

    @Test
    void shouldReturnEveryFieldOfAPublishedRecord() throws Exception {

        HttpResponse<String> published = publish("{\"partition\":2,\"records\":[{\"eventId\":\"order-17\",\"key\":\""
                + BASE64.encodeToString("customer-4".getBytes(StandardCharsets.UTF_8)) + "\",\"value\":\""
                + BASE64.encodeToString("{\"total\":42}".getBytes(StandardCharsets.UTF_8)) + "\"},{\"value\":\"\"}]}");
        assertEquals(200, published.statusCode(), published.body());

        JsonNode records = fetched(fetch(2, "offset=0"), 2, 2, 2);

        assertEquals(2, records.size());
        JsonNode first = records.get(0);
        assertEquals(List.of("offset", "timestamp", "eventId", "key", "value"), fieldNames(first));
        assertEquals(0, first.get("offset").asLong());
        assertEquals("2026-12-18T09:00:00.123Z", first.get("timestamp").asText());
        assertEquals("order-17", first.get("eventId").asText());
        assertEquals("Y3VzdG9tZXItNA==", first.get("key").asText());
        assertEquals("eyJ0b3RhbCI6NDJ9", first.get("value").asText());
        assertEquals(List.of("offset", "timestamp", "value"), fieldNames(records.get(1)), "Absent fields are left out");
        assertEquals("", records.get(1).get("value").asText());
    }

    @Test
    void shouldReturnBinaryBytesExactlyAsCanonicalBase64() throws Exception {

        byte[] value = new byte[256];
        for (int i = 0; i < value.length; i++) {
            value[i] = (byte) i;
        }
        byte[] key = {0, (byte) 0xff, '"', '\\', '\n', (byte) 0xfb};
        partitionLogs.append(invoices, 0, List.of(new RecordInput(Optional.empty(), Optional.of(key), value)));

        JsonNode record = fetched(fetch(0, "offset=0"), 0, 1, 1).get(0);

        assertEquals(BASE64.encodeToString(value), record.get("value").asText());
        assertEquals(BASE64.encodeToString(key), record.get("key").asText());
        assertArrayEquals(value, DECODER.decode(record.get("value").asText()));
    }

    @Test
    void shouldFetchFromOffsetZeroAMiddleOffsetAndTheEnd() throws Exception {

        appendValues(1, 6);

        assertEquals(List.of("v0", "v1", "v2", "v3", "v4", "v5"), values(fetched(fetch(1, "offset=0"), 1, 6, 6)));
        assertEquals(List.of(3L, 4L, 5L), offsets(fetched(fetch(1, "offset=3"), 1, 6, 6)));
        assertEquals(0, fetched(fetch(1, "offset=6"), 1, 6, 6).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"7", "8", "1000000", "9223372036854775807"})
    void shouldRefuseOffsetsBeyondTheEnd(String offset) throws Exception {
        appendValues(1, 6);
        assertError(fetch(1, "offset=" + offset), BrokerError.OFFSET_OUT_OF_RANGE);
    }

    @Test
    void shouldFetchAnEmptyPartition() throws Exception {
        assertEquals(0, fetched(fetch(3, "offset=0"), 3, 0, 0).size());
        assertError(fetch(3, "offset=1"), BrokerError.OFFSET_OUT_OF_RANGE);
    }

    // ========================================================
    // Bounds
    // ========================================================

    @Test
    void shouldUseTheRecordLimitOfTheBrokerByDefault() throws Exception {

        appendValues(0, 10);

        assertEquals(List.of(0L, 1L, 2L, 3L, 4L, 5L, 6L), offsets(fetched(fetch(0, "offset=0"), 0, 7, 10)));
        assertEquals(List.of(7L, 8L, 9L), offsets(fetched(fetch(0, "offset=7"), 0, 10, 10)));
    }

    @Test
    void shouldLowerTheRecordBoundOnRequest() throws Exception {

        appendValues(0, 10);

        assertEquals(List.of(2L, 3L), offsets(fetched(fetch(0, "offset=2&maxRecords=2"), 0, 4, 10)));
        assertEquals(List.of(9L), offsets(fetched(fetch(0, "maxRecords=7&offset=9"), 0, 10, 10)));
    }

    @Test
    void shouldStopAtTheByteBound() throws Exception {

        for (int i = 0; i < 5; i++) {
            partitionLogs.append(invoices, 0, List.of(RecordInput.of(new byte[300])));
        }

        // 1024 bytes by default: three values of 300 bytes.
        assertEquals(3, fetched(fetch(0, "offset=0"), 0, 3, 5).size());
        assertEquals(2, fetched(fetch(0, "offset=0&maxBytes=899"), 0, 2, 5).size());
        assertEquals(3, fetched(fetch(0, "offset=0&maxBytes=900"), 0, 3, 5).size());
        assertEquals(1, fetched(fetch(0, "offset=4&maxBytes=1024"), 0, 5, 5).size());
    }

    @Test
    void shouldReturnOneRecordLargerThanTheByteBound() throws Exception {

        partitionLogs.append(invoices, 0, List.of(RecordInput.of(new byte[512]), RecordInput.of(new byte[512])));

        assertEquals(1, fetched(fetch(0, "offset=0&maxBytes=1"), 0, 1, 2).size());
        assertEquals(1, fetched(fetch(0, "offset=1&maxBytes=1"), 0, 2, 2).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "offset",
            "offset=",
            "offset=-1",
            "offset=01",
            "offset=+1",
            "offset=1.0",
            "offset=1e3",
            "offset=%31",
            "offset=0x1",
            "offset=1&offset=2",
            "offset=1&",
            "&offset=1",
            "offset=1&&maxRecords=1",
            "OFFSET=1",
            "offset=1;maxRecords=2",
            "maxRecords=1",
            "offset=1&partition=1",
            "offset=99999999999999999999",
            "offset=9223372036854775808",
            "offset=0&maxRecords=0",
            "offset=0&maxRecords=8",
            "offset=0&maxRecords=01",
            "offset=0&maxBytes=0",
            "offset=0&maxBytes=1025",
            "offset=0&maxRecords=-1",
            "offset=0&maxBytes=99999999999"
    })
    void shouldRefuseInvalidQueries(String query) throws Exception {
        appendValues(0, 3);
        assertError(fetch(0, query), BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldRefuseAFetchWithoutAQuery() throws Exception {
        assertError(get("/api/v1/topics/invoices/partitions/0/records", BILLING_TOKEN), BrokerError.INVALID_REQUEST);
    }

    // ========================================================
    // Access and paths
    // ========================================================

    @Test
    void shouldLetOnlyTheOwnerFetch() throws Exception {

        appendValues(0, 1);
        String target = "/api/v1/topics/invoices/partitions/0/records?offset=0";

        assertError(get(target, ADMIN_TOKEN), BrokerError.FORBIDDEN);
        assertError(get(target, SHIPPING_TOKEN), BrokerError.TOPIC_NOT_FOUND);
        assertError(get("/api/v1/topics/orders/partitions/0/records?offset=0", BILLING_TOKEN),
                BrokerError.TOPIC_NOT_FOUND);
        assertError(get(target, null), BrokerError.UNAUTHORIZED);
        assertError(get(target, "wrong-token"), BrokerError.UNAUTHORIZED);
        assertEquals(1, fetched(get(target, BILLING_TOKEN), 0, 1, 1).size());
    }

    @Test
    void shouldCheckTheTopicBeforeTheQuery() throws Exception {
        assertError(get("/api/v1/topics/invoices/partitions/0/records?offset=x", SHIPPING_TOKEN),
                BrokerError.TOPIC_NOT_FOUND);
        assertError(get("/api/v1/topics/invoices/partitions/0/records?offset=x", ADMIN_TOKEN), BrokerError.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"4", "5", "99999999999", "9223372036854775807"})
    void shouldRefuseUnknownPartitions(String partition) throws Exception {
        assertError(get("/api/v1/topics/invoices/partitions/" + partition + "/records?offset=0", BILLING_TOKEN),
                BrokerError.PARTITION_NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {"01", "-1", "x", "1.0", "+1", "99999999999999999999"})
    void shouldRefuseInvalidPartitionNumbers(String partition) throws Exception {
        assertError(get("/api/v1/topics/invoices/partitions/" + partition + "/records?offset=0", BILLING_TOKEN),
                BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldRefuseAnInvalidTopicName() throws Exception {
        assertError(get("/api/v1/topics/Invoices/partitions/0/records?offset=0", BILLING_TOKEN),
                BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldAllowOnlyGet() throws Exception {

        HttpResponse<String> post = client.send(HttpRequest.newBuilder(
                        uri("/api/v1/topics/invoices/partitions/0/records?offset=0"))
                .header("Authorization", "Bearer " + BILLING_TOKEN)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());

        assertError(post, BrokerError.METHOD_NOT_ALLOWED);
        assertEquals("GET", post.headers().firstValue("Allow").orElseThrow());
    }

    @Test
    void shouldLeaveOtherPathsToOtherResources() throws Exception {
        assertError(get("/api/v1/topics/invoices/partitions/0?offset=0", BILLING_TOKEN), BrokerError.NOT_FOUND);
        assertError(get("/api/v1/topics/invoices/partitions/0/records/1?offset=0", BILLING_TOKEN),
                BrokerError.NOT_FOUND);
        assertError(get("/api/v1/topics/invoices/segments/0/records?offset=0", BILLING_TOKEN), BrokerError.NOT_FOUND);
    }

    // ========================================================
    // Failures
    // ========================================================

    @ParameterizedTest
    @EnumSource(LogException.Reason.class)
    void shouldMapEveryRefusedFetch(LogException.Reason reason) throws Exception {

        startServer((topic, partition, offset, maxRecords, maxBytes) -> {
            throw new LogException(reason);
        });

        BrokerError expected = switch (reason) {
            case INVALID_BATCH -> BrokerError.INVALID_REQUEST;
            case TOO_LARGE -> BrokerError.PAYLOAD_TOO_LARGE;
            case STORAGE_FULL -> BrokerError.STORAGE_FULL;
            case UNAVAILABLE -> BrokerError.PARTITION_UNAVAILABLE;
            case OFFSET_OUT_OF_RANGE -> BrokerError.OFFSET_OUT_OF_RANGE;
        };

        HttpResponse<String> response = fetch(0, "offset=0");

        assertError(response, expected);
        assertFalse(response.body().contains(temporary.toString()));
    }

    @Test
    void shouldPassTheRequestedBoundsToTheLog() throws Exception {

        List<String> seen = new CopyOnWriteArrayList<>();
        startServer((topic, partition, offset, maxRecords, maxBytes) -> {
            seen.add(topic.name().value() + "/" + partition + "@" + offset + " " + maxRecords + " " + maxBytes);
            return new PartitionLog.Fetched(List.of(), offset, offset);
        });

        fetched(fetch(3, "offset=5&maxRecords=2&maxBytes=100"), 3, 5, 5);
        fetched(fetch(1, "offset=0"), 1, 0, 0);

        assertEquals(List.of("invoices/3@5 2 100", "invoices/1@0 7 1024"), seen);
    }

    @Test
    void shouldAnswerUnavailableForAFencedPartition() throws Exception {

        appendValues(1, 2);
        partitionLogs.log(invoices, 1).close();
        assertError(publish("{\"partition\":1,\"records\":[{\"value\":\"YQ==\"}]}"), BrokerError.PARTITION_UNAVAILABLE);

        assertError(fetch(1, "offset=0"), BrokerError.PARTITION_UNAVAILABLE);
        assertEquals(0, fetched(fetch(2, "offset=0"), 2, 0, 0).size());
    }

    @Test
    void shouldQuarantineADamagedRecordAndReportItInHealth() throws Exception {

        appendValues(2, 3);
        Path file = registry.partitionLogFile(invoices, 2);
        byte[] bytes = Files.readAllBytes(file);

        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "rw")) {
            raf.seek(bytes.length - 1);
            raf.write('X');
        }

        HttpResponse<String> response = fetch(2, "offset=0");

        assertError(response, BrokerError.PARTITION_UNAVAILABLE);
        assertFalse(response.body().contains(file.toString()));
        assertFalse(response.body().contains("checksum"));
        assertEquals("{\"status\":\"DEGRADED\",\"unavailablePartitions\":1}", get("/broker/health", null).body());
        assertEquals(PartitionLog.State.QUARANTINED, partitionLogs.log(invoices, 2).state());
        assertEquals(0, fetched(fetch(1, "offset=0"), 1, 0, 0).size(), "Other partitions keep serving");
    }

    // ========================================================
    // Concurrency
    // ========================================================

    @Test
    void shouldServeOrderedCommittedRecordsWhileProducersPublish() throws Exception {

        int producers = 4;
        int perProducer = 30;
        int total = producers * perProducer;
        ExecutorService executor = Executors.newFixedThreadPool(producers + 2);
        Map<String, Long> acknowledged = new ConcurrentHashMap<>();

        try {
            List<Future<?>> publishing = new ArrayList<>();

            for (int p = 0; p < producers; p++) {
                int producer = p;
                publishing.add(executor.submit(() -> {
                    for (int n = 0; n < perProducer; n++) {
                        String eventId = "p" + producer + "-" + n;
                        HttpResponse<String> response = publish("{\"partition\":0,\"records\":[{\"eventId\":\""
                                + eventId + "\",\"value\":\"" + BASE64.encodeToString(eventId.getBytes(
                                StandardCharsets.UTF_8)) + "\"}]}");
                        assertEquals(200, response.statusCode(), response.body());
                        acknowledged.put(eventId, body(response).get("baseOffset").asLong());
                    }
                    return null;
                }));
            }

            List<Future<List<JsonNode>>> consumers = new ArrayList<>();

            for (int c = 0; c < 2; c++) {
                consumers.add(executor.submit(() -> {
                    List<JsonNode> seen = new ArrayList<>();
                    long next = 0;
                    while (next < total) {
                        HttpResponse<String> response = fetch(0, "offset=" + next + "&maxRecords=3");
                        assertEquals(200, response.statusCode(), response.body());
                        JsonNode body = body(response);
                        JsonNode records = body.get("records");
                        for (int i = 0; i < records.size(); i++) {
                            assertEquals(next + i, records.get(i).get("offset").asLong());
                            seen.add(records.get(i));
                        }
                        assertTrue(body.get("nextOffset").asLong() <= body.get("logEndOffset").asLong());
                        next = body.get("nextOffset").asLong();
                    }
                    return seen;
                }));
            }

            for (Future<?> producer : publishing) {
                producer.get(60, TimeUnit.SECONDS);
            }

            for (Future<List<JsonNode>> consumer : consumers) {
                List<JsonNode> seen = consumer.get(60, TimeUnit.SECONDS);
                assertEquals(total, seen.size());
                Set<String> eventIds = new HashSet<>();

                for (JsonNode record : seen) {
                    String eventId = record.get("eventId").asText();
                    assertTrue(eventIds.add(eventId), "No record twice");
                    assertEquals(acknowledged.get(eventId), record.get("offset").asLong(),
                            "The record is at its acknowledged offset");
                    assertEquals(eventId, new String(DECODER.decode(record.get("value").asText()),
                            StandardCharsets.UTF_8));
                }
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(total, acknowledged.size());
    }

    @Test
    void shouldReturnTheSameRecordsAsTheLogHolds() throws Exception {

        for (int i = 0; i < 40; i++) {
            append(3, "record-" + i);
        }

        List<String> fetchedValues = new ArrayList<>();
        long next = 0;
        while (true) {
            JsonNode body = body(fetch(3, "offset=" + next + "&maxRecords=6"));
            values(body.get("records")).forEach(fetchedValues::add);
            if (body.get("records").isEmpty()) {
                break;
            }
            next = body.get("nextOffset").asLong();
        }

        PartitionLog log = partitionLogs.log(invoices, 3);
        List<String> truth = new ArrayList<>();
        log.read(0, 1000, Long.MAX_VALUE).records().forEach(r -> truth.add(new String(r.value(),
                StandardCharsets.UTF_8)));

        assertEquals(truth, fetchedValues);
        assertEquals(40, truth.size());
    }
}
