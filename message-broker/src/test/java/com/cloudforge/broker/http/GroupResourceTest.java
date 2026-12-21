package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.group.GroupOffsets;
import com.cloudforge.broker.log.LogException;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.log.RecordInput;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class GroupResourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T09:00:00.123Z"), ZoneOffset.UTC);

    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String BILLING_TOKEN = "billing-token-for-tests";
    private static final String SHIPPING_TOKEN = "shipping-token-for-tests";

    private static final ResourceName BILLING = new ResourceName("billing");
    private static final ResourceName SHIPPING = new ResourceName("shipping");

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(BILLING, TokenHash.of(BILLING_TOKEN), SHIPPING, TokenHash.of(SHIPPING_TOKEN)));

    private static final BrokerLimits LIMITS = limits(0);

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final List<String> logs = new CopyOnWriteArrayList<>();

    private StorageRoot storage;
    private TopicRegistry registry;
    private PartitionLogs partitionLogs;
    private GroupOffsets offsets;
    private BrokerServer server;
    private Topic invoices;

    private static BrokerLimits limits(long minFreeDiskBytes) {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(), d.maxPartitionBytes(),
                minFreeDiskBytes, d.maxConcurrentRequests(), d.maxFetchRecords(), d.maxFetchBytes());
    }

    @BeforeEach
    void start() throws Exception {
        storage = StorageRoot.open(temporary.resolve("data"));
        registry = TopicRegistry.open(storage, LIMITS, Set.of(BILLING, SHIPPING), CLOCK, logs::add);
        invoices = registry.create(new ResourceName("invoices"), 4, BILLING).topic();
        registry.create(new ResourceName("parcels"), 2, SHIPPING);
        partitionLogs = PartitionLogs.open(registry, LIMITS, SyncPolicy.ALWAYS, CLOCK, logs::add);
        offsets = GroupOffsets.open(storage.directory(), LIMITS, CLOCK, logs::add);
        startServer();
    }

    private void startServer() throws IOException {
        if (server != null) {
            server.close();
        }
        ErrorResponses errors = new ErrorResponses(CLOCK);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 32, AUTHENTICATOR,
                new BrokerApi(List.of(new TopicResource(registry, errors),
                        new RecordResource(registry, new PartitionSelector(), partitionLogs, LIMITS, errors),
                        new FetchResource(registry, partitionLogs, LIMITS, errors),
                        new GroupResource(registry, offsets, partitionLogs, errors))),
                errors, logs::add, Duration.ZERO);
    }

    @AfterEach
    void stop() {
        server.close();
        offsets.close();
        partitionLogs.close();
        storage.close();
    }

    // ========================================================
    // Helpers
    // ========================================================

    private URI uri(String target) {
        return URI.create("http://127.0.0.1:" + server.address().getPort() + target);
    }

    private HttpResponse<String> send(String method, String target, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(target));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> commit(String group, String token, String body) throws Exception {
        return send("POST", "/api/v1/groups/" + group + "/offsets", token, body);
    }

    private HttpResponse<String> commit(String group, String body) throws Exception {
        return commit(group, BILLING_TOKEN, body);
    }

    private HttpResponse<String> committed(String group, String token, String topic) throws Exception {
        return send("GET", "/api/v1/groups/" + group + "/offsets?topic=" + topic, token, null);
    }

    private static String body(String topic, long... pairs) {
        StringBuilder text = new StringBuilder("{\"topic\":\"" + topic + "\",\"offsets\":[");
        for (int i = 0; i < pairs.length; i += 2) {
            text.append(i == 0 ? "" : ",").append("{\"partition\":").append(pairs[i])
                    .append(",\"offset\":").append(pairs[i + 1]).append('}');
        }
        return text.append("]}").toString();
    }

    private void appendValues(int partition, int count) throws LogException {
        for (int i = 0; i < count; i++) {
            partitionLogs.append(invoices, partition, List.of(RecordInput.of(("v" + i).getBytes(StandardCharsets.UTF_8))));
        }
    }

    private static JsonNode json(HttpResponse<String> response) throws IOException {
        return JSON.readTree(response.body());
    }

    private static void assertError(HttpResponse<String> response, BrokerError error) throws IOException {
        assertEquals(error.status(), response.statusCode(), response.body());
        JsonNode body = json(response);
        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size(), "The error never echoes the request");
    }

    private static void assertOffsets(HttpResponse<String> response, String group, String topic, String offsets)
            throws IOException {
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("{\"group\":\"" + group + "\",\"topic\":\"" + topic + "\",\"offsets\":" + offsets + "}",
                response.body());
    }

    // ========================================================
    // Commit and read
    // ========================================================

    @Test
    void shouldCommitAndReadTheNextOffsetsOfAGroup() throws Exception {

        appendValues(0, 5);
        appendValues(2, 20);

        assertOffsets(commit("readers", body("invoices", 2, 17, 0, 5)), "readers", "invoices",
                "[{\"partition\":0,\"offset\":5},{\"partition\":2,\"offset\":17}]");
        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices",
                "[{\"partition\":0,\"offset\":5},{\"partition\":2,\"offset\":17}]");
    }

    @Test
    void shouldReadNoOffsetsOfAGroupWithoutCommits() throws Exception {
        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices", "[]");
    }

    @Test
    void shouldAcceptTheSameCommitAgain() throws Exception {

        appendValues(1, 3);
        commit("readers", body("invoices", 1, 3));

        assertOffsets(commit("readers", body("invoices", 1, 3)), "readers", "invoices",
                "[{\"partition\":1,\"offset\":3}]");
    }

    @Test
    void shouldRefuseAnOffsetThatMovesBackwards() throws Exception {

        appendValues(0, 5);
        appendValues(1, 5);
        commit("readers", body("invoices", 0, 4, 1, 4));

        assertError(commit("readers", body("invoices", 0, 5, 1, 3)), BrokerError.OFFSET_REGRESSION);
        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices",
                "[{\"partition\":0,\"offset\":4},{\"partition\":1,\"offset\":4}]");
    }

    @Test
    void shouldAcceptTheLogEndAndRefuseBeyondIt() throws Exception {

        appendValues(3, 2);

        assertOffsets(commit("readers", body("invoices", 3, 2)), "readers", "invoices",
                "[{\"partition\":3,\"offset\":2}]");
        assertError(commit("readers", body("invoices", 3, 3)), BrokerError.OFFSET_OUT_OF_RANGE);
        assertError(commit("readers", body("invoices", 0, 1)), BrokerError.OFFSET_OUT_OF_RANGE);
        assertOffsets(commit("other", body("invoices", 0, 0)), "other", "invoices",
                "[{\"partition\":0,\"offset\":0}]");
    }

    @Test
    void shouldRefuseUnknownPartitions() throws Exception {
        assertError(commit("readers", body("invoices", 4, 0)), BrokerError.PARTITION_NOT_FOUND);
        assertError(commit("readers", body("invoices", 0, 0, 1000, 0)), BrokerError.PARTITION_NOT_FOUND);
        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices", "[]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "[]",
            "{\"topic\":\"invoices\"}",
            "{\"offsets\":[{\"partition\":0,\"offset\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[]}",
            "{\"topic\":\"invoices\",\"offsets\":{}}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":0}],\"group\":\"x\"}",
            "{\"topic\":\"Invoices\",\"offsets\":[{\"partition\":0,\"offset\":0}]}",
            "{\"topic\":7,\"offsets\":[{\"partition\":0,\"offset\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"offset\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":0,\"x\":1}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":-1,\"offset\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":-1}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":1.5}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":\"1\"}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":\"0\",\"offset\":1}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":3000000000,\"offset\":1}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":99999999999999999999}]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":0},{\"partition\":0,\"offset\":0}]}",
            "{\"topic\":\"invoices\",\"offsets\":[0]}",
            "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":0}],\"topic\":\"invoices\"}"
    })
    void shouldRefuseInvalidCommits(String request) throws Exception {
        assertError(commit("readers", request), BrokerError.INVALID_REQUEST);
        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices", "[]");
    }

    @Test
    void shouldRefuseMoreEntriesThanAnyTopicHasPartitions() throws Exception {
        long[] pairs = new long[2 * 257];
        for (int i = 0; i < 257; i++) {
            pairs[2 * i] = i;
        }
        assertError(commit("readers", body("invoices", pairs)), BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldRefuseABodyThatIsNotJson() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/v1/groups/readers/offsets"))
                .header("Authorization", "Bearer " + BILLING_TOKEN).header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString(body("invoices", 0, 0))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertError(response, BrokerError.UNSUPPORTED_MEDIA_TYPE);
    }

    // ========================================================
    // Access and isolation
    // ========================================================

    @Test
    void shouldLetOnlyTheOwnerCommitAndRead() throws Exception {

        assertError(commit("readers", ADMIN_TOKEN, body("invoices", 0, 0)), BrokerError.FORBIDDEN);
        assertError(commit("readers", SHIPPING_TOKEN, body("invoices", 0, 0)), BrokerError.TOPIC_NOT_FOUND);
        assertError(commit("readers", body("refunds", 0, 0)), BrokerError.TOPIC_NOT_FOUND);
        assertError(commit("readers", null, body("invoices", 0, 0)), BrokerError.UNAUTHORIZED);
        assertError(committed("readers", ADMIN_TOKEN, "invoices"), BrokerError.FORBIDDEN);
        assertError(committed("readers", SHIPPING_TOKEN, "invoices"), BrokerError.TOPIC_NOT_FOUND);
        assertError(committed("readers", null, "invoices"), BrokerError.UNAUTHORIZED);
    }

    @Test
    void shouldKeepGroupsAndClientsApart() throws Exception {

        appendValues(0, 10);
        partitionLogs.append(registry.require(new com.cloudforge.broker.auth.Principal.Client(SHIPPING),
                new ResourceName("parcels")), 0, List.of(RecordInput.of(new byte[]{1})));

        commit("readers", body("invoices", 0, 8));
        commit("audit", body("invoices", 0, 2));
        assertOffsets(commit("readers", SHIPPING_TOKEN, body("parcels", 0, 1)), "readers", "parcels",
                "[{\"partition\":0,\"offset\":1}]");

        assertOffsets(committed("readers", BILLING_TOKEN, "invoices"), "readers", "invoices",
                "[{\"partition\":0,\"offset\":8}]");
        assertOffsets(committed("audit", BILLING_TOKEN, "invoices"), "audit", "invoices",
                "[{\"partition\":0,\"offset\":2}]");
        assertOffsets(committed("readers", SHIPPING_TOKEN, "parcels"), "readers", "parcels",
                "[{\"partition\":0,\"offset\":1}]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Readers", "-readers", "a..b", "r_" + "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"})
    void shouldRefuseInvalidGroupNames(String group) throws Exception {
        assertError(commit(group, body("invoices", 0, 0)), BrokerError.INVALID_REQUEST);
        assertError(committed(group, BILLING_TOKEN, "invoices"), BrokerError.INVALID_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?", "?topic=", "?topic=Invoices", "?topic=invoices&x=1", "?name=invoices",
            "?topic=invoices&topic=invoices"})
    void shouldRefuseInvalidReadQueries(String query) throws Exception {
        assertError(send("GET", "/api/v1/groups/readers/offsets" + query, BILLING_TOKEN, null),
                BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldRefuseAQueryOnACommit() throws Exception {
        assertError(send("POST", "/api/v1/groups/readers/offsets?topic=invoices", BILLING_TOKEN,
                body("invoices", 0, 0)), BrokerError.INVALID_REQUEST);
    }

    @Test
    void shouldAllowOnlyGetAndPost() throws Exception {
        HttpResponse<String> response = send("DELETE", "/api/v1/groups/readers/offsets", BILLING_TOKEN, null);
        assertError(response, BrokerError.METHOD_NOT_ALLOWED);
        assertEquals("GET, POST", response.headers().firstValue("Allow").orElseThrow());
    }

    @Test
    void shouldLeaveOtherPathsToOtherResources() throws Exception {
        assertError(send("GET", "/api/v1/groups/readers", BILLING_TOKEN, null), BrokerError.NOT_FOUND);
        assertError(send("GET", "/api/v1/groups/readers/offsets/0", BILLING_TOKEN, null), BrokerError.NOT_FOUND);
    }

    // ========================================================
    // Failures
    // ========================================================

    @Test
    void shouldAnswerStorageFullWhenTheJournalHasNoRoom() throws Exception {

        offsets.close();
        offsets = GroupOffsets.open(storage.directory(), limits(BrokerLimits.TIB), CLOCK, logs::add);
        startServer();

        assertError(commit("readers", body("invoices", 0, 0)), BrokerError.STORAGE_FULL);
    }

    @Test
    void shouldAnswerAnInternalErrorWhenTheJournalIsClosed() throws Exception {

        offsets.close();

        HttpResponse<String> response = commit("readers", body("invoices", 0, 0));

        assertError(response, BrokerError.INTERNAL_ERROR);
        assertFalse(response.body().contains(temporary.toString()));
    }

    @Test
    void shouldAnswerUnavailableWhenTheLogEndCannotBeRead() throws Exception {

        ErrorResponses errors = new ErrorResponses(CLOCK);
        server.close();
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 32, AUTHENTICATOR,
                new BrokerApi(List.of(new GroupResource(registry, offsets, (topic, partition) -> {
                    throw new LogException(LogException.Reason.UNAVAILABLE);
                }, errors))), errors, logs::add, Duration.ZERO);

        assertError(commit("readers", body("invoices", 0, 0)), BrokerError.PARTITION_UNAVAILABLE);
    }

    // ========================================================
    // Resume and concurrency
    // ========================================================

    @Test
    void shouldResumeEachGroupFromItsCommittedOffsetAfterARestart() throws Exception {

        appendValues(0, 10);
        appendValues(1, 10);
        commit("readers", body("invoices", 0, 7, 1, 2));
        commit("audit", body("invoices", 0, 3));

        server.close();
        offsets.close();
        offsets = GroupOffsets.open(storage.directory(), LIMITS, CLOCK, logs::add);
        startServer();

        for (String[] resume : new String[][]{{"readers", "0", "7"}, {"readers", "1", "2"}, {"audit", "0", "3"}}) {
            JsonNode committed = json(committed(resume[0], BILLING_TOKEN, "invoices")).get("offsets");
            long offset = -1;
            for (JsonNode entry : committed) {
                if (entry.get("partition").asText().equals(resume[1])) {
                    offset = entry.get("offset").asLong();
                }
            }
            assertEquals(Long.parseLong(resume[2]), offset);

            JsonNode fetched = json(send("GET", "/api/v1/topics/invoices/partitions/" + resume[1]
                    + "/records?offset=" + offset, BILLING_TOKEN, null));
            JsonNode first = fetched.get("records").get(0);
            assertEquals(offset, first.get("offset").asLong());
            assertEquals("v" + offset, new String(Base64.getDecoder().decode(first.get("value").asText()),
                    StandardCharsets.UTF_8));
        }
    }

    @Test
    void shouldKeepTheHighestOffsetOfConcurrentCommitsPerGroup() throws Exception {

        appendValues(0, 100);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        Map<String, Long> highest = new ConcurrentHashMap<>();
        List<Future<?>> committers = new ArrayList<>();

        try {
            for (int t = 0; t < 8; t++) {
                String group = t % 2 == 0 ? "readers" : "audit";
                committers.add(executor.submit(() -> {
                    for (int n = 0; n < 25; n++) {
                        long offset = ThreadLocalRandom.current().nextLong(101);
                        HttpResponse<String> response = commit(group, body("invoices", 0, offset));
                        if (response.statusCode() == 200) {
                            highest.merge(group, offset, Math::max);
                        } else {
                            assertError(response, BrokerError.OFFSET_REGRESSION);
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> committer : committers) {
                committer.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        for (String group : List.of("readers", "audit")) {
            assertOffsets(committed(group, BILLING_TOKEN, "invoices"), group, "invoices",
                    "[{\"partition\":0,\"offset\":" + highest.get(group) + "}]");
        }
        assertTrue(highest.size() == 2);
    }
}
