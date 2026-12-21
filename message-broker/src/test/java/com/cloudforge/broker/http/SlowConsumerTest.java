package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.group.GroupOffsets;
import com.cloudforge.broker.log.PartitionLogs;
import com.cloudforge.broker.log.RecordInput;
import com.cloudforge.broker.model.ResourceName;
import com.cloudforge.broker.partition.PartitionSelector;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.Topic;
import com.cloudforge.broker.topic.TopicRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Consumers that request a large answer and do not read it must not
 * stop appends, commits or the fetches of other clients.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class SlowConsumerTest {

    /** Fetches may use 4 of the 8 permits, one client 2 of them. */
    private static final int PERMITS = 8;

    private static final int VALUE_BYTES = (int) BrokerLimits.MIB;

    private static final List<String> CLIENTS = List.of("billing", "shipping", "audit");

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<Socket> stalled = new ArrayList<>();

    private StorageRoot storage;
    private PartitionLogs partitions;
    private GroupOffsets offsets;
    private BrokerServer server;

    private static String token(String client) {
        return client + "-token-for-tests";
    }

    private static BrokerLimits limits() {
        BrokerLimits d = BrokerLimits.DEFAULTS;
        return new BrokerLimits(d.maxValueBytes(), d.maxKeyBytes(), d.maxBatchRecords(), d.maxBatchBytes(),
                d.maxPartitionsPerTopic(), d.maxTopics(), d.maxTotalPartitions(), d.maxPartitionBytes(), 0,
                PERMITS, d.maxFetchRecords(), d.maxFetchBytes());
    }

    /** One topic per client, named after it, with 8 MiB on partition 0 and nothing on partition 1. */
    @BeforeEach
    void start() throws Exception {

        Clock clock = Clock.systemUTC();
        BrokerLimits limits = limits();
        storage = StorageRoot.open(temporary.resolve("data"));
        TopicRegistry registry = TopicRegistry.open(storage, limits,
                CLIENTS.stream().map(ResourceName::new).collect(Collectors.toSet()), clock, logs::add);
        partitions = PartitionLogs.open(registry, limits, SyncPolicy.OS, clock, logs::add);
        offsets = GroupOffsets.open(storage.directory(), limits, clock, logs::add);

        for (String name : CLIENTS) {
            Topic topic = registry.create(new ResourceName(name), 2, new ResourceName(name)).topic();
            for (int i = 0; i < 8; i++) {
                partitions.append(topic, 0, List.of(RecordInput.of(new byte[VALUE_BYTES])));
            }
        }

        BrokerAuthenticator authenticator = new BrokerAuthenticator(Optional.empty(), Map.of(
                new ResourceName("billing"), TokenHash.of(token("billing")),
                new ResourceName("shipping"), TokenHash.of(token("shipping")),
                new ResourceName("audit"), TokenHash.of(token("audit"))));
        ErrorResponses errors = new ErrorResponses(clock);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), PERMITS, authenticator,
                new BrokerApi(List.of(
                        new RecordResource(registry, new PartitionSelector(), partitions, limits, errors),
                        new FetchResource(registry, partitions, limits, errors),
                        new GroupResource(registry, offsets, partitions, errors))),
                errors, logs::add, Duration.ZERO, partitions::unavailableCount);
    }

    @AfterEach
    void stop() throws IOException {
        for (Socket socket : stalled) {
            socket.close();
        }
        server.close();
        offsets.close();
        partitions.close();
        storage.close();
    }

    /**
     * Requests more than ten million bytes and reads only the status
     * of the answer: the fetch holds its place from then on. A place
     * is returned just after the client has the answer, so a refusal
     * right after another fetch is tried again.
     */
    private Socket stall(String name) throws Exception {

        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();

        while (System.nanoTime() < deadline) {
            Socket socket = send(name);
            String status = new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII);
            if ("HTTP/1.1 200".equals(status)) {
                return socket;
            }
            assertEquals("HTTP/1.1 503", status);
            socket.close();
            Thread.sleep(20);
        }

        return fail("No fetch of " + name + " was accepted");
    }

    private Socket send(String name) throws IOException {

        Socket socket = new Socket();
        stalled.add(socket);
        socket.setReceiveBufferSize(4_096);
        socket.setSoTimeout(30_000);
        socket.connect(server.address(), 5_000);
        socket.getOutputStream().write(("GET /api/v1/topics/" + name + "/partitions/0/records?offset=0 HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\nAuthorization: Bearer " + token(name) + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        return socket;
    }

    private HttpRequest.Builder request(String target, String name) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.address().getPort() + target))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token(name));
    }

    private HttpResponse<String> fetch(String name, long offset) throws Exception {
        return client.send(request("/api/v1/topics/" + name + "/partitions/1/records?offset=" + offset, name).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String target, String name, String body) throws Exception {
        return client.send(request(target, name).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertAppendsAndCommits(String name) throws Exception {

        HttpResponse<String> published = post("/api/v1/topics/" + name + "/records", name,
                "{\"partition\":0,\"records\":[{\"value\":\"YQ==\"}]}");
        assertEquals(200, published.statusCode(), published.body());

        HttpResponse<String> committed = post("/api/v1/groups/readers/offsets", name,
                "{\"topic\":\"" + name + "\",\"offsets\":[{\"partition\":0,\"offset\":1}]}");
        assertEquals(200, committed.statusCode(), committed.body());
    }

    private static void assertBusy(HttpResponse<String> response) {
        assertEquals(503, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"BROKER_BUSY\""), response.body());
        assertEquals("1", response.headers().firstValue("Retry-After").orElseThrow());
    }

    /** Fetches from the small partition, again while the place of an earlier fetch is not yet returned. */
    private void awaitFetch(String name, long offset, int expected) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        HttpResponse<String> response = fetch(name, offset);
        while (response.statusCode() == 503 && System.nanoTime() < deadline) {
            Thread.sleep(20);
            response = fetch(name, offset);
        }
        assertEquals(expected, response.statusCode(), response.body());
    }

    @Test
    void shouldKeepAppendsCommitsAndOtherClientsRunningWhileOneClientStalls() throws Exception {

        stall("billing");
        assertEquals(200, fetch("billing", 0).statusCode(), "One place of the client is free");
        stall("billing");

        assertBusy(fetch("billing", 0));

        assertAppendsAndCommits("billing");
        assertAppendsAndCommits("shipping");
        assertEquals(200, fetch("shipping", 0).statusCode());
        assertEquals(200, fetch("audit", 0).statusCode());
    }

    @Test
    void shouldKeepAppendsAndCommitsRunningWhileFetchesUseTheirWholeShare() throws Exception {

        stall("billing");
        stall("billing");
        stall("shipping");
        stall("shipping");

        assertBusy(fetch("audit", 0));

        for (String name : CLIENTS) {
            assertAppendsAndCommits(name);
        }
        assertEquals(PERMITS - 4, awaitPermits(PERMITS - 4));
    }

    @Test
    void shouldReturnThePlacesOfConsumersThatDisconnect() throws Exception {

        Socket first = stall("billing");
        Socket second = stall("billing");
        assertBusy(fetch("billing", 0));

        first.close();
        second.close();

        awaitFetch("billing", 0, 200);
        assertEquals(PERMITS, awaitPermits(PERMITS));
    }

    @Test
    void shouldReturnThePlaceOfARefusedFetch() throws Exception {

        for (int i = 0; i < 5; i++) {
            awaitFetch("billing", 9, 400);
        }

        awaitFetch("billing", 0, 200);
    }

    /** The permit is returned just after the client has the answer. */
    private int awaitPermits(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (server.availablePermits() != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        return server.availablePermits();
    }
}
