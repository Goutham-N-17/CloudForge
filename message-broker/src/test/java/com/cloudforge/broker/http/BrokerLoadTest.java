package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.group.GroupOffsets;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.log.RecordAppender;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.partition.PartitionSelector;
import com.cloudforge.broker.storage.StorageRoot;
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

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Administrators, producers and consumer groups that use the API of one broker at once. */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class BrokerLoadTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String SHOP_TOKEN = "shop-token-for-tests";
    private static final ResourceName SHOP = new ResourceName("shop");
    private static final Clock CLOCK = Clock.systemUTC();

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private StorageRoot storage;
    private TopicRegistry registry;
    private PartitionLogs partitions;
    private GroupOffsets offsets;
    private BrokerServer server;

    @BeforeEach
    void open() throws Exception {
        storage = StorageRoot.open(temporary.resolve("data"));
        registry = TopicRegistry.open(storage, BrokerLimits.DEFAULTS, Set.of(SHOP), CLOCK, logs::add);
        partitions = PartitionLogs.open(registry, BrokerLimits.DEFAULTS, SyncPolicy.OS, CLOCK, logs::add);
        offsets = GroupOffsets.open(storage.directory(), BrokerLimits.DEFAULTS, CLOCK, logs::add);
    }

    private void serve(int permits, RecordAppender appender) throws Exception {
        ErrorResponses errors = new ErrorResponses(CLOCK);
        BrokerLimits limits = BrokerLimits.DEFAULTS;
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), permits,
                new BrokerAuthenticator(Optional.of(TokenHash.of(ADMIN_TOKEN)),
                        Map.of(SHOP, TokenHash.of(SHOP_TOKEN))),
                new BrokerApi(List.of(new TopicResource(registry, errors),
                        new RecordResource(registry, new PartitionSelector(), appender, limits, errors),
                        new FetchResource(registry, partitions, limits, errors),
                        new GroupResource(registry, offsets, partitions, errors))),
                errors, logs::add, Duration.ZERO, partitions::unavailableCount);
    }

    @AfterEach
    void close() {
        executor.shutdownNow();
        if (server != null) {
            server.close();
        }
        offsets.close();
        partitions.close();
        storage.close();
    }

    private HttpRequest.Builder request(String target, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.address().getPort() + target))
                .timeout(Duration.ofSeconds(60)).header("Authorization", "Bearer " + token);
    }

    /** Reads a resource, again while the permits of answered requests are not yet returned. */
    private JsonNode get(String target) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        HttpResponse<String> answer = client.send(request(target, SHOP_TOKEN).build(),
                HttpResponse.BodyHandlers.ofString());
        while (answer.statusCode() == 503 && System.nanoTime() < deadline) {
            Thread.sleep(10);
            answer = client.send(request(target, SHOP_TOKEN).build(), HttpResponse.BodyHandlers.ofString());
        }
        assertEquals(200, answer.statusCode(), answer.body());
        return JSON.readTree(answer.body());
    }

    private HttpResponse<String> post(String target, String token, String body) throws Exception {
        return client.send(request(target, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> create(int count) throws Exception {
        return post("/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"orders\",\"partitions\":" + count + ",\"owner\":\"shop\"}");
    }

    private HttpResponse<String> publish(String eventId) throws Exception {
        return post("/api/v1/topics/orders/records", SHOP_TOKEN,
                "{\"records\":[{\"eventId\":\"" + eventId + "\",\"value\":\"YQ==\"}]}");
    }

    /** Runs the tasks at the same time and returns their results in order. */
    private <T> List<T> together(List<Callable<T>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> task : tasks) {
            futures.add(executor.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(120, TimeUnit.SECONDS));
        }
        return results;
    }

    private Set<String> storedEventIds(int count) throws Exception {
        Set<String> eventIds = new HashSet<>();
        for (int partition = 0; partition < count; partition++) {
            long offset = 0;
            while (true) {
                JsonNode body = get("/api/v1/topics/orders/partitions/" + partition + "/records?offset=" + offset);
                for (JsonNode record : body.get("records")) {
                    assertEquals(offset++, record.get("offset").asLong());
                    assertTrue(eventIds.add(record.get("eventId").asText()), "Stored once");
                }
                if (body.get("records").isEmpty()) {
                    break;
                }
            }
        }
        return eventIds;
    }

    @Test
    void shouldCreateATopicOnceForRequestsAtTheSameTime() throws Exception {

        serve(64, partitions);

        List<Callable<HttpResponse<String>>> requests = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            requests.add(() -> create(4));
        }

        List<HttpResponse<String>> answers = together(requests);

        assertEquals(1, answers.stream().filter(answer -> answer.statusCode() == 201).count());
        assertEquals(15, answers.stream().filter(answer -> answer.statusCode() == 200).count());
        assertEquals(1, answers.stream().map(HttpResponse::body).distinct().count(), "All name the same topic");
        assertEquals(1, get("/api/v1/topics").get("topics").size());
        assertEquals(200, publish("first").statusCode());
    }

    @ParameterizedTest(name = "{0} partitions")
    @ValueSource(ints = {1, 4})
    void shouldDeliverEveryRecordOnceToEveryGroupWhileProducersPublish(int count) throws Exception {

        serve(64, partitions);
        assertEquals(201, create(count).statusCode());

        int producers = 8;
        int perProducer = 100;
        Set<String> published = ConcurrentHashMap.newKeySet();
        AtomicInteger running = new AtomicInteger(producers);
        Map<String, Set<String>> processed = new ConcurrentHashMap<>();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int producer = 0; producer < producers; producer++) {
            int id = producer;
            tasks.add(() -> {
                try {
                    for (int sequence = 0; sequence < perProducer; sequence++) {
                        HttpResponse<String> answer = publish(id + "-" + sequence);
                        assertEquals(200, answer.statusCode(), answer.body());
                        published.add(id + "-" + sequence);
                    }
                } finally {
                    running.decrementAndGet();
                }
                return null;
            });
        }

        for (String group : List.of("readers", "audit")) {
            processed.put(group, ConcurrentHashMap.newKeySet());
            for (int partition = 0; partition < count; partition++) {
                int read = partition;
                tasks.add(() -> consume(group, read, running, processed.get(group)));
            }
        }

        together(tasks);

        assertEquals(producers * perProducer, published.size());
        assertEquals(published, storedEventIds(count));

        for (String group : List.of("readers", "audit")) {
            assertEquals(published, processed.get(group), group);
            long committed = 0;
            for (JsonNode entry : get("/api/v1/groups/" + group + "/offsets?topic=orders").get("offsets")) {
                committed += entry.get("offset").asLong();
            }
            assertEquals(published.size(), committed, group);
        }
    }

    /** The documented loop on one partition until the producers are done and the log end is reached. */
    private Void consume(String group, int partition, AtomicInteger running, Set<String> processed)
            throws Exception {

        long offset = 0;

        while (true) {

            // Read before the fetch: an empty answer afterwards is then the end of the log.
            boolean done = running.get() == 0;
            JsonNode body = get("/api/v1/topics/orders/partitions/" + partition + "/records?offset=" + offset
                    + "&maxRecords=7");

            for (JsonNode record : body.get("records")) {
                assertEquals(offset++, record.get("offset").asLong(), "In order and without gaps");
                assertTrue(processed.add(record.get("eventId").asText()), "Delivered once");
            }

            if (body.get("records").isEmpty()) {
                if (done) {
                    return null;
                }
                Thread.sleep(5);
                continue;
            }

            HttpResponse<String> commit = post("/api/v1/groups/" + group + "/offsets", SHOP_TOKEN,
                    "{\"topic\":\"orders\",\"offsets\":[{\"partition\":" + partition + ",\"offset\":" + offset
                            + "}]}");
            assertEquals(200, commit.statusCode(), commit.body());
        }
    }

    @Test
    void shouldStoreExactlyTheAcceptedRequestsWhenSaturated() throws Exception {

        // The first two appends keep both permits until a request was refused.
        CountDownLatch refused = new CountDownLatch(1);
        AtomicInteger appends = new AtomicInteger();
        AtomicBoolean waited = new AtomicBoolean(true);

        serve(2, (topic, partition, records) -> {
            if (appends.incrementAndGet() <= 2) {
                try {
                    if (!refused.await(60, TimeUnit.SECONDS)) {
                        waited.set(false);
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            return partitions.append(topic, partition, records);
        });

        assertEquals(201, create(4).statusCode());
        awaitPermits(2);

        Set<String> accepted = ConcurrentHashMap.newKeySet();
        AtomicInteger busy = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();

        for (int producer = 0; producer < 16; producer++) {
            int id = producer;
            tasks.add(() -> {
                for (int sequence = 0; sequence < 25; sequence++) {
                    String eventId = id + "-" + sequence;
                    HttpResponse<String> answer = publish(eventId);
                    if (answer.statusCode() == 200) {
                        accepted.add(eventId);
                    } else {
                        assertEquals(503, answer.statusCode(), answer.body());
                        assertTrue(answer.body().contains("\"BROKER_BUSY\""), answer.body());
                        assertEquals("1", answer.headers().firstValue("Retry-After").orElseThrow());
                        busy.incrementAndGet();
                        refused.countDown();
                    }
                }
                return null;
            });
        }

        together(tasks);

        assertTrue(waited.get(), "A request was refused while both permits were in use");
        assertEquals(16 * 25, accepted.size() + busy.get());
        assertTrue(accepted.size() >= 2 && busy.get() >= 1, accepted.size() + " accepted, " + busy.get() + " busy");

        awaitPermits(2);
        assertEquals(new TreeSet<>(accepted), new TreeSet<>(storedEventIds(4)));
        assertEquals("{\"status\":\"UP\"}", client.send(request("/broker/health", SHOP_TOKEN).build(),
                HttpResponse.BodyHandlers.ofString()).body());
    }

    /** A permit is returned just after the client has its answer. */
    private void awaitPermits(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (server.availablePermits() != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, server.availablePermits());
    }
}
