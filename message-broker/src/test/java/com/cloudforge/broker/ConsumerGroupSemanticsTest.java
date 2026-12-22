package com.cloudforge.broker;

import com.cloudforge.broker.GroupConsumer.Crash;
import com.cloudforge.broker.GroupConsumer.Order;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the broker and its consumers as separate processes and ends
 * them at every point of the consumer loop, to show which records a
 * group receives again and that none is lost when it commits after
 * processing.
 *
 * <p>Ten records lie on one partition; a consumer reads four at a
 * time, so the batches are 0 to 3, 4 to 7, and 8 and 9.
 */
@Timeout(value = 180, unit = TimeUnit.SECONDS)
class ConsumerGroupSemanticsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ADMIN_TOKEN = "semantics-test-admin-token";
    private static final String CLIENT_TOKEN = "semantics-test-shop-token";
    private static final Duration PROCESS_TIMEOUT = Duration.ofSeconds(60);

    private static final int RECORDS = 10;

    @TempDir
    Path temporary;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final List<Process> processes = new ArrayList<>();

    private Process broker;
    private Path brokerOutput;
    private int port;

    @BeforeEach
    void start() throws Exception {
        startBroker(List.of(), Map.of());
        assertEquals(201, post("/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"orders\",\"partitions\":1,\"owner\":\"shop\"}").statusCode());
    }

    @AfterEach
    void stop() throws InterruptedException {
        for (Process process : processes) {
            process.destroyForcibly();
            process.waitFor(30, TimeUnit.SECONDS);
        }
    }

    // ========================================================
    // Processes
    // ========================================================

    private Process launch(List<String> options, Class<?> main, List<String> arguments, Map<String, String> settings,
                           Path output) throws IOException {

        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(options);
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), main.getName()));
        command.addAll(arguments);

        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().keySet().removeIf(key -> key.startsWith("CLOUDFORGE_"));
        builder.environment().putAll(settings);

        Process process = builder.start();
        processes.add(process);
        return process;
    }

    /** Starts the broker on a new port, on another one if a different process took it in between. */
    private void startBroker(List<String> options, Map<String, String> settings) throws Exception {

        for (int attempt = 1; ; attempt++) {

            port = FreePorts.next();

            Map<String, String> environment = new HashMap<>(Map.of(
                    BrokerConfig.DATA_DIR, temporary.resolve("data").toString(),
                    BrokerConfig.PORT, String.valueOf(port),
                    BrokerConfig.ADMIN_TOKEN_HASH, TokenHash.of(ADMIN_TOKEN).hex(),
                    BrokerConfig.CLIENTS, "shop=" + TokenHash.of(CLIENT_TOKEN).hex()));
            environment.putAll(settings);

            brokerOutput = Files.createTempFile(temporary, "broker-", ".log");
            broker = launch(options, BrokerApplication.class, List.of(), environment, brokerOutput);
            String expected = "Broker listening on 127.0.0.1:" + port;

            if (!waitForBrokerOutput(expected) && attempt < FreePorts.BIND_ATTEMPTS
                    && FreePorts.wasTaken(Files.readString(brokerOutput), port)) {
                continue;
            }

            awaitBrokerOutput(expected);
            return;
        }
    }

    /** Waits until the output contains the text, the broker ends or the time runs out. */
    private boolean waitForBrokerOutput(String expected) throws Exception {
        long deadline = System.nanoTime() + PROCESS_TIMEOUT.toNanos();
        while (!Files.readString(brokerOutput).contains(expected) && broker.isAlive()
                && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        return Files.readString(brokerOutput).contains(expected);
    }

    private void awaitBrokerOutput(String expected) throws Exception {
        assertTrue(waitForBrokerOutput(expected),
                "Missing \"" + expected + "\" in: " + Files.readString(brokerOutput));
    }

    private void killBroker() throws InterruptedException {
        broker.destroyForcibly();
        assertTrue(broker.waitFor(PROCESS_TIMEOUT.toSeconds(), TimeUnit.SECONDS), "The broker did not exit");
    }

    /** Runs a consumer of the group until the log end or its crash, and returns its exit code. */
    private int consume(String group, Order order, Crash crash, long crashOffset) throws Exception {

        Path output = Files.createTempFile(temporary, "consumer-", ".log");
        Process consumer = launch(List.of(), GroupConsumer.class, List.of(String.valueOf(port), group,
                temporary.toString(), order.name(), crash.name(), String.valueOf(crashOffset)),
                Map.of("TOKEN", CLIENT_TOKEN), output);

        assertTrue(consumer.waitFor(PROCESS_TIMEOUT.toSeconds(), TimeUnit.SECONDS), "The consumer did not exit");
        int exit = consumer.exitValue();
        assertTrue(exit == 0 || exit == GroupConsumer.CRASHED, Files.readString(output));
        return exit;
    }

    private void crash(String group, Crash crash, long offset) throws Exception {
        assertEquals(GroupConsumer.CRASHED, consume(group, Order.PROCESS_THEN_COMMIT, crash, offset));
    }

    private void finish(String group) throws Exception {
        assertEquals(0, consume(group, Order.PROCESS_THEN_COMMIT, Crash.NEVER, 0));
    }

    // ========================================================
    // Requests
    // ========================================================

    private HttpRequest.Builder request(String target, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + target))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> get(String target) throws Exception {
        return client.send(request(target, CLIENT_TOKEN).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String target, String token, String body) throws Exception {
        return client.send(request(target, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private void publish(int from, int to) throws Exception {
        for (int n = from; n < to; n++) {
            assertEquals(200, post("/api/v1/topics/orders/records", CLIENT_TOKEN,
                    "{\"records\":[{\"eventId\":\"order-" + n + "\",\"value\":\"YQ==\"}]}").statusCode());
        }
    }

    private HttpResponse<String> commit(String group, long offset) throws Exception {
        return post("/api/v1/groups/" + group + "/offsets", CLIENT_TOKEN,
                "{\"topic\":\"orders\",\"offsets\":[{\"partition\":0,\"offset\":" + offset + "}]}");
    }

    private long committed(String group) throws Exception {
        JsonNode offsets = JSON.readTree(get("/api/v1/groups/" + group + "/offsets?topic=orders").body())
                .get("offsets");
        return offsets.isEmpty() ? -1 : offsets.get(0).get("offset").asLong();
    }

    private static List<String> orders(int... numbers) {
        return IntStream.of(numbers).mapToObj(n -> "order-" + n).toList();
    }

    private static List<String> allOrders() {
        return orders(IntStream.range(0, RECORDS).toArray());
    }

    private List<String> attempts(String group) throws IOException {
        return Files.readAllLines(GroupConsumer.attempts(temporary, group));
    }

    private List<String> effects(String group) throws IOException {
        return Files.readAllLines(GroupConsumer.effects(temporary, group));
    }

    // ========================================================
    // Crash windows
    // ========================================================

    @Test
    void shouldRedeliverTheOpenBatchAfterACrashBeforeProcessing() throws Exception {

        publish(0, RECORDS);
        crash("readers", Crash.BEFORE_PROCESSING, 5);

        assertEquals(4, committed("readers"));
        assertEquals(orders(0, 1, 2, 3, 4), attempts("readers"));

        finish("readers");

        // Record 4 was processed before the crash and comes again; record 5 was not lost.
        assertEquals(orders(0, 1, 2, 3, 4, 4, 5, 6, 7, 8, 9), attempts("readers"));
        assertEquals(allOrders(), effects("readers"));
        assertEquals(RECORDS, committed("readers"));
    }

    @Test
    void shouldRedeliverProcessedRecordsAfterACrashBeforeTheCommit() throws Exception {

        publish(0, RECORDS);
        crash("readers", Crash.AFTER_PROCESSING, 7);

        assertEquals(4, committed("readers"));
        assertEquals(orders(0, 1, 2, 3, 4, 5, 6, 7), effects("readers"));

        finish("readers");

        // The whole batch is processed twice; the event IDs keep its effects single.
        assertEquals(orders(0, 1, 2, 3, 4, 5, 6, 7, 4, 5, 6, 7, 8, 9), attempts("readers"));
        assertEquals(allOrders(), effects("readers"));
        assertEquals(RECORDS, committed("readers"));
    }

    @Test
    void shouldNotRedeliverAfterACrashBehindTheCommit() throws Exception {

        publish(0, RECORDS);
        crash("readers", Crash.AFTER_COMMIT, 7);

        assertEquals(8, committed("readers"));

        finish("readers");

        assertEquals(allOrders(), attempts("readers"));
        assertEquals(allOrders(), effects("readers"));
    }

    @Test
    void shouldLoseRecordsWhenAConsumerCommitsBeforeProcessing() throws Exception {

        publish(0, RECORDS);
        assertEquals(GroupConsumer.CRASHED,
                consume("careless", Order.COMMIT_THEN_PROCESS, Crash.BEFORE_PROCESSING, 5));

        assertEquals(8, committed("careless"));

        finish("careless");

        // Records 5, 6 and 7 are never delivered again: the documented reason for the order of the loop.
        assertEquals(orders(0, 1, 2, 3, 4, 8, 9), attempts("careless"));
    }

    @Test
    void shouldRedeliverWhenTheConsumerAndTheBrokerCrash() throws Exception {

        publish(0, RECORDS);
        crash("readers", Crash.AFTER_PROCESSING, 6);
        killBroker();
        startBroker(List.of(), Map.of());

        assertEquals(4, committed("readers"));

        finish("readers");

        assertEquals(orders(0, 1, 2, 3, 4, 5, 6, 4, 5, 6, 7, 8, 9), attempts("readers"));
        assertEquals(allOrders(), effects("readers"));
    }

    // ========================================================
    // Independent groups and the boundary of one consumer
    // ========================================================

    @Test
    void shouldLetTwoGroupsConsumeIndependently() throws Exception {

        publish(0, 6);
        crash("readers", Crash.BEFORE_PROCESSING, 5);
        finish("audit");

        assertEquals(4, committed("readers"));
        assertEquals(6, committed("audit"));

        publish(6, RECORDS);
        finish("audit");

        assertEquals(4, committed("readers"), "One group never moves another");
        assertEquals(allOrders(), attempts("audit"));

        finish("readers");

        assertEquals(allOrders(), effects("readers"));
        assertEquals(allOrders(), attempts("audit"));
        assertEquals(RECORDS, committed("readers"));
        assertEquals(RECORDS, committed("audit"));
    }

    @Test
    void shouldGiveTwoConsumersOfOneGroupTheSameRecordsAndRefuseTheLateCommit() throws Exception {

        publish(0, RECORDS);

        String range = "/api/v1/topics/orders/partitions/0/records?offset=0&maxRecords=";
        JsonNode slow = JSON.readTree(get(range + 4).body());
        JsonNode fast = JSON.readTree(get(range + 10).body());

        // Nothing assigns the partition to one of them: both have record 0.
        assertEquals("order-0", slow.get("records").get(0).get("eventId").asText());
        assertEquals("order-0", fast.get("records").get(0).get("eventId").asText());

        assertEquals(200, commit("readers", fast.get("nextOffset").asLong()).statusCode());

        HttpResponse<String> late = commit("readers", slow.get("nextOffset").asLong());

        assertEquals(409, late.statusCode(), late.body());
        assertTrue(late.body().contains("\"OFFSET_REGRESSION\""), late.body());
        assertEquals(RECORDS, committed("readers"));
    }

    // ========================================================
    // A consumer that stops reading
    // ========================================================

    @Test
    void shouldDisconnectAConsumerThatStopsReading() throws Exception {

        String value = Base64.getEncoder().encodeToString(new byte[1024 * 1024]);
        for (int n = 0; n < 8; n++) {
            assertEquals(200, post("/api/v1/topics/orders/records", CLIENT_TOKEN,
                    "{\"records\":[{\"value\":\"" + value + "\"}]}").statusCode());
        }

        // One request at a time, so the stalled fetch keeps the only permit until it is disconnected.
        killBroker();
        startBroker(List.of("-Dsun.net.httpserver.maxRspTime=3"), Map.of(BrokerConfig.MAX_CONCURRENT_REQUESTS, "1"));

        try (Socket socket = new Socket()) {

            socket.setReceiveBufferSize(4_096);
            socket.setSoTimeout(30_000);
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            socket.getOutputStream().write(("GET /api/v1/topics/orders/partitions/0/records?offset=0 HTTP/1.1\r\n"
                    + "Host: 127.0.0.1\r\nAuthorization: Bearer " + CLIENT_TOKEN + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            assertEquals("HTTP/1.1 200",
                    new String(socket.getInputStream().readNBytes(12), StandardCharsets.US_ASCII));

            // The socket stays open and unread; only the broker can end this.
            awaitBrokerOutput("Broker request failed: ");
            assertEquals(200, awaitPermit().statusCode());
        }
    }

    private HttpResponse<String> awaitPermit() throws Exception {
        long deadline = System.nanoTime() + PROCESS_TIMEOUT.toNanos();
        HttpResponse<String> response = get("/api/v1/topics/orders");
        while (response.statusCode() == 503 && System.nanoTime() < deadline) {
            Thread.sleep(50);
            response = get("/api/v1/topics/orders");
        }
        return response;
    }
}
