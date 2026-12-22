package com.cloudforge.broker;

import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerConfig;
import com.cloudforge.broker.config.BrokerLimits;
import com.cloudforge.broker.config.SyncPolicy;
import com.cloudforge.broker.log.LogTestAccess;
import com.cloudforge.broker.log.PartitionLog;
import com.cloudforge.broker.log.Record;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the broker as a separate process, as an operator starts it,
 * to verify exit codes, exclusive storage ownership across processes
 * and the release of the storage after SIGTERM and SIGKILL.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class BrokerProcessTest {

    private static final String ADMIN_TOKEN = "process-test-admin-token";

    private static final String CLIENT_TOKEN = "process-test-billing-token";

    private static final Duration START_TIMEOUT = Duration.ofSeconds(30);

    @TempDir
    Path temporary;

    private final List<Process> processes = new ArrayList<>();

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @AfterEach
    void stopProcesses() throws InterruptedException {
        for (Process process : processes) {
            process.destroyForcibly();
            process.waitFor(30, TimeUnit.SECONDS);
        }
    }

    private Path data() {
        return temporary.resolve("data");
    }

    private Map<String, String> validEnvironment(int port) {

        Map<String, String> environment = new HashMap<>();
        environment.put(BrokerConfig.DATA_DIR, data().toString());
        environment.put(BrokerConfig.PORT, String.valueOf(port));
        environment.put(BrokerConfig.ADMIN_TOKEN_HASH, TokenHash.of(ADMIN_TOKEN).hex());
        environment.put(BrokerConfig.CLIENTS, "billing=" + TokenHash.of(CLIENT_TOKEN).hex());
        return environment;
    }

    private record Started(Process process, Path output, int port) {

        /**
         * The output without the note the java launcher prints when
         * JDK_JAVA_OPTIONS is set, as in the full regression run.
         */
        String text() throws IOException {
            return Files.readAllLines(output, StandardCharsets.UTF_8).stream()
                    .filter(line -> !line.startsWith("NOTE: Picked up JDK_JAVA_OPTIONS"))
                    .collect(Collectors.joining("\n"));
        }
    }

    private Started launch(Map<String, String> settings) throws IOException {
        return launch(settings, -1);
    }

    private Started launch(Map<String, String> settings, int port) throws IOException {

        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                BrokerApplication.class.getName());

        // No inherited CloudForge setting may influence the process.
        builder.environment().keySet().removeIf(key -> key.startsWith("CLOUDFORGE_"));
        builder.environment().putAll(settings);

        Path output = Files.createTempFile(temporary, "broker-", ".log");
        builder.redirectErrorStream(true);
        builder.redirectOutput(output.toFile());

        Process process = builder.start();
        processes.add(process);

        return new Started(process, output, port);
    }

    /** Starts a broker on a new port, on another one if a different process took it in between. */
    private Started startListening() throws Exception {

        for (int attempt = 1; ; attempt++) {

            int port = FreePorts.next();
            Started broker = launch(validEnvironment(port), port);
            String expected = "Broker listening on 127.0.0.1:" + port;

            if (!waitForOutput(broker, expected) && attempt < FreePorts.BIND_ATTEMPTS
                    && FreePorts.wasTaken(broker.text(), port)) {
                continue;
            }

            awaitOutput(broker, expected);
            return broker;
        }
    }

    private static void awaitOutput(Started broker, String expected) throws Exception {
        assertTrue(waitForOutput(broker, expected), "Missing \"" + expected + "\" in: " + broker.text());
    }

    /** Waits until the output contains the text, the process ends or the time runs out. */
    private static boolean waitForOutput(Started broker, String expected) throws Exception {

        long deadline = System.nanoTime() + START_TIMEOUT.toNanos();

        while (System.nanoTime() < deadline) {
            if (broker.text().contains(expected)) {
                return true;
            }
            if (!broker.process().isAlive()) {
                break;
            }
            Thread.sleep(20);
        }

        return broker.text().contains(expected);
    }

    private static int exitCode(Started broker) throws InterruptedException {
        assertTrue(broker.process().waitFor(START_TIMEOUT.toSeconds(), TimeUnit.SECONDS), "The broker did not exit");
        return broker.process().exitValue();
    }

    private HttpResponse<String> get(int port, String path, String token) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));

        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(int port, String path, String token, String body) throws Exception {

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void shouldServeAndStopGracefullyOnSigterm() throws Exception {

        Started broker = startListening();
        int port = broker.port();

        assertEquals(200, get(port, "/broker/health", null).statusCode());
        assertEquals(401, get(port, "/api/v1/topics", null).statusCode());
        assertEquals(200, get(port, "/api/v1/topics", ADMIN_TOKEN).statusCode());
        assertEquals(404, get(port, "/api/v1/records", ADMIN_TOKEN).statusCode());

        broker.process().destroy();

        assertEquals(143, exitCode(broker));
        assertTrue(broker.text().contains("Broker stopping"), broker.text());
        assertTrue(broker.text().contains("Broker stopped"), broker.text());
        assertFalse(broker.text().contains(ADMIN_TOKEN));
        assertFalse(broker.text().contains(TokenHash.of(ADMIN_TOKEN).hex()));

        assertDoesNotThrow(() -> StorageRoot.open(data()).close());
    }

    @Test
    void shouldRefuseASecondBrokerOnTheSameDataDirectory() throws Exception {

        int port = startListening().port();

        Started second = launch(validEnvironment(FreePorts.next()));

        assertEquals(3, exitCode(second));
        assertEquals("Broker storage could not be opened: The data directory is in use by another broker",
                second.text().strip());

        // The lock is held across processes, also against this one.
        StorageException error = assertThrows(StorageException.class, () -> StorageRoot.open(data()));
        assertEquals("The data directory is in use by another broker", error.getMessage());

        assertEquals(200, get(port, "/broker/health", null).statusCode());
    }

    @Test
    void shouldKeepTheLockWhenTheSameProcessOpensTheDirectoryAgain() throws Exception {

        try (StorageRoot held = StorageRoot.open(data())) {

            // On Linux, closing a second channel of the lock file would
            // release the lock of the first one for the whole process.
            assertThrows(StorageException.class, () -> StorageRoot.open(data()));

            Started broker = launch(validEnvironment(FreePorts.next()));

            assertEquals(3, exitCode(broker));
            assertTrue(broker.text().contains("The data directory is in use by another broker"), broker.text());
            assertTrue(held.isHeld());
        }
    }

    @Test
    void shouldRecognizeAPortThatAnotherProcessTook() throws Exception {

        try (ServerSocket other = new ServerSocket()) {

            other.bind(new InetSocketAddress("127.0.0.1", FreePorts.next()));
            int port = other.getLocalPort();

            Started broker = launch(validEnvironment(port), port);

            assertEquals(3, exitCode(broker));
            assertTrue(FreePorts.wasTaken(broker.text(), port), broker.text());
            assertFalse(FreePorts.wasTaken(broker.text(), port + 1), broker.text());
        }
    }

    @Test
    void shouldReleaseTheStorageWhenKilled() throws Exception {

        Started first = startListening();

        first.process().destroyForcibly();
        exitCode(first);

        int port = startListening().port();

        assertEquals(200, get(port, "/broker/health", null).statusCode());
    }

    @Test
    void shouldExitWithCodeTwoForInvalidConfigurationWithoutTheValue() throws Exception {

        Map<String, String> settings = validEnvironment(FreePorts.next());
        settings.put(BrokerConfig.ADMIN_TOKEN_HASH, "super-secret-admin-token");

        Started broker = launch(settings);

        assertEquals(2, exitCode(broker));
        assertEquals("Invalid broker configuration: "
                + "CLOUDFORGE_BROKER_ADMIN_TOKEN_HASH must have 64 hexadecimal characters", broker.text().strip());
        assertFalse(Files.exists(data()), "Nothing is created before the configuration is valid");
    }

    @Test
    void shouldExitWithCodeTwoWithoutADataDirectory() throws Exception {

        Map<String, String> settings = validEnvironment(FreePorts.next());
        settings.remove(BrokerConfig.DATA_DIR);

        Started broker = launch(settings);

        assertEquals(2, exitCode(broker));
        assertEquals("Invalid broker configuration: CLOUDFORGE_BROKER_DATA_DIR is required", broker.text().strip());
    }

    @Test
    void shouldExitWithCodeThreeForUnsafeStorage() throws Exception {

        Path shared = temporary.resolve("shared");
        Files.createDirectory(shared);
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxrwxrwx"));

        Map<String, String> settings = validEnvironment(FreePorts.next());
        settings.put(BrokerConfig.DATA_DIR, shared.resolve("data").toString());

        Started broker = launch(settings);

        assertEquals(3, exitCode(broker));
        assertEquals("Broker storage could not be opened: The parent of the data directory must belong to "
                + "the broker user and be writable by it only", broker.text().strip());
        assertFalse(broker.text().contains(shared.toString()));
    }

    @Test
    void shouldExitWithCodeThreeAndReleaseTheStorageWhenThePortIsTaken() throws Exception {

        try (ServerSocket taken = new ServerSocket()) {

            taken.bind(new InetSocketAddress("127.0.0.1", 0));

            Started broker = launch(validEnvironment(taken.getLocalPort()));

            assertEquals(3, exitCode(broker));
            assertTrue(broker.text().contains("Broker could not listen on"), broker.text());
        }

        assertDoesNotThrow(() -> StorageRoot.open(data()).close());
    }

    @Test
    void shouldKeepTopicsAfterSigkillAndRestart() throws Exception {

        Started first = startListening();
        int port = first.port();

        HttpResponse<String> created = post(port, "/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\"}");

        assertEquals(201, created.statusCode(), created.body());
        awaitOutput(first, "Topic created: invoices with 4 partitions for billing");

        first.process().destroyForcibly();
        exitCode(first);

        Started second = startListening();
        int restartPort = second.port();

        assertTrue(second.text().contains("Topics loaded: 1 topics with 4 partitions"), second.text());
        assertTrue(second.text().contains("Partition logs opened: 4"), second.text());

        Path topicDirectory = onlyTopicDirectory();
        for (int partition = 0; partition < 4; partition++) {
            assertTrue(Files.isRegularFile(topicDirectory.resolve(Integer.toString(partition)).resolve("partition.log")));
        }

        HttpResponse<String> topic = get(restartPort, "/api/v1/topics/invoices", CLIENT_TOKEN);

        assertEquals(200, topic.statusCode());
        assertEquals(created.body(), topic.body());

        HttpResponse<String> again = post(restartPort, "/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"invoices\",\"partitions\":4,\"owner\":\"billing\"}");

        assertEquals(200, again.statusCode());
        assertEquals(created.body(), again.body());
        assertFalse(second.text().contains(CLIENT_TOKEN));
    }

    @Test
    void shouldExitWithCodeThreeForInvalidTopicMetadataAndKeepIt() throws Exception {

        StorageRoot.open(data()).close();

        Path metadata = data().resolve("topics.json");
        byte[] damaged = "{\"version\":1,\"topics\":[".getBytes(StandardCharsets.UTF_8);
        Files.write(metadata, damaged);

        Started broker = launch(validEnvironment(FreePorts.next()));

        assertEquals(3, exitCode(broker));
        assertTrue(broker.text().strip().endsWith(
                "Broker storage could not be opened: The topic metadata is not valid"), broker.text());
        assertFalse(broker.text().contains("Broker listening"), broker.text());
        assertArrayEquals(damaged, Files.readAllBytes(metadata));

        // The storage was released for the next attempt.
        assertDoesNotThrow(() -> StorageRoot.open(data()).close());
    }

    private Path onlyTopicDirectory() throws IOException {
        try (Stream<Path> entries = Files.list(data().resolve("topics"))) {
            List<Path> topics = entries.toList();
            assertEquals(1, topics.size(), topics.toString());
            return topics.get(0);
        }
    }

    @Test
    void shouldKeepEveryAcknowledgedRecordAfterSigkillAndContinue() throws Exception {

        ObjectMapper json = new ObjectMapper();
        Started first = startListening();
        int port = first.port();

        assertEquals(201, post(port, "/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"invoices\",\"partitions\":2,\"owner\":\"billing\"}").statusCode());

        List<JsonNode> acknowledgements = new ArrayList<>();

        for (int n = 0; n < 40; n++) {
            String value = Base64.getEncoder().encodeToString(("record-" + n).getBytes(StandardCharsets.UTF_8));
            HttpResponse<String> published = post(port, "/api/v1/topics/invoices/records", CLIENT_TOKEN,
                    "{\"records\":[{\"eventId\":\"event-" + n + "\",\"value\":\"" + value + "\"}]}");
            assertEquals(200, published.statusCode(), published.body());
            acknowledgements.add(json.readTree(published.body()));
        }

        first.process().destroyForcibly();
        exitCode(first);

        // The broker is gone; its logs are read directly.
        Path topicDirectory = onlyTopicDirectory();
        int stored = 0;

        for (int partition = 0; partition < 2; partition++) {
            try (PartitionLog log = PartitionLog.open(
                    topicDirectory.resolve(Integer.toString(partition)).resolve("partition.log"), "check",
                    BrokerLimits.DEFAULTS, SyncPolicy.ALWAYS, Clock.systemUTC(), line -> { })) {

                List<Record> records = LogTestAccess.records(log);
                stored += records.size();

                for (int n = 0; n < acknowledgements.size(); n++) {
                    JsonNode acknowledgement = acknowledgements.get(n);
                    if (acknowledgement.get("partition").asInt() == partition) {
                        Record record = records.get(acknowledgement.get("baseOffset").asInt());
                        assertEquals("event-" + n, record.eventId().orElseThrow());
                        assertEquals("record-" + n, new String(record.value(), StandardCharsets.UTF_8));
                    }
                }
            }
        }

        assertEquals(40, stored);

        Started second = startListening();
        int restartPort = second.port();
        HttpResponse<String> next = post(restartPort, "/api/v1/topics/invoices/records", CLIENT_TOKEN,
                "{\"partition\":0,\"records\":[{\"value\":\"YQ==\"}]}");

        assertEquals(200, next.statusCode(), next.body());
        assertEquals(20, json.readTree(next.body()).get("baseOffset").asInt());

        // The restarted broker serves every acknowledged record at its answered offset.
        for (int partition = 0; partition < 2; partition++) {
            HttpResponse<String> fetched = get(restartPort, "/api/v1/topics/invoices/partitions/" + partition
                    + "/records?offset=0", CLIENT_TOKEN);
            assertEquals(200, fetched.statusCode(), fetched.body());
            JsonNode records = json.readTree(fetched.body()).get("records");

            for (int n = 0; n < acknowledgements.size(); n++) {
                JsonNode acknowledgement = acknowledgements.get(n);
                if (acknowledgement.get("partition").asInt() == partition) {
                    JsonNode record = records.get(acknowledgement.get("baseOffset").asInt());
                    assertEquals("event-" + n, record.get("eventId").asText());
                    assertEquals("record-" + n, new String(Base64.getDecoder().decode(record.get("value").asText()),
                            StandardCharsets.UTF_8));
                }
            }

            assertEquals(partition == 0 ? 21 : 20, records.size());
        }

        assertFalse(second.text().contains(CLIENT_TOKEN));
    }

    @Test
    void shouldResumeEveryGroupFromItsCommittedOffsetAfterSigkill() throws Exception {

        ObjectMapper json = new ObjectMapper();
        Started first = startListening();
        int port = first.port();

        assertEquals(201, post(port, "/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"invoices\",\"partitions\":2,\"owner\":\"billing\"}").statusCode());

        for (int n = 0; n < 10; n++) {
            String value = Base64.getEncoder().encodeToString(("record-" + n).getBytes(StandardCharsets.UTF_8));
            assertEquals(200, post(port, "/api/v1/topics/invoices/records", CLIENT_TOKEN,
                    "{\"partition\":0,\"records\":[{\"value\":\"" + value + "\"}]}").statusCode());
        }

        HttpResponse<String> readers = post(port, "/api/v1/groups/readers/offsets", CLIENT_TOKEN,
                "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":7}]}");
        HttpResponse<String> audit = post(port, "/api/v1/groups/audit/offsets", CLIENT_TOKEN,
                "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":3},{\"partition\":1,\"offset\":0}]}");

        assertEquals(200, readers.statusCode(), readers.body());
        assertEquals(200, audit.statusCode(), audit.body());

        first.process().destroyForcibly();
        exitCode(first);

        assertEquals("rw-------", PosixFilePermissions.toString(
                Files.getPosixFilePermissions(data().resolve("offsets.log"))));

        Started second = startListening();
        int restartPort = second.port();

        assertTrue(second.text().contains("Consumer-group offsets loaded: 2 groups and topics"), second.text());
        assertEquals("{\"group\":\"readers\",\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":7}]}",
                get(restartPort, "/api/v1/groups/readers/offsets?topic=invoices", CLIENT_TOKEN).body());
        assertEquals("{\"group\":\"audit\",\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":3},"
                + "{\"partition\":1,\"offset\":0}]}",
                get(restartPort, "/api/v1/groups/audit/offsets?topic=invoices", CLIENT_TOKEN).body());

        // Each group continues from its own committed offset.
        for (int offset : new int[] {7, 3}) {
            JsonNode record = json.readTree(get(restartPort, "/api/v1/topics/invoices/partitions/0/records?offset="
                    + offset + "&maxRecords=1", CLIENT_TOKEN).body()).get("records").get(0);
            assertEquals(offset, record.get("offset").asInt());
            assertEquals("record-" + offset, new String(Base64.getDecoder().decode(record.get("value").asText()),
                    StandardCharsets.UTF_8));
        }

        HttpResponse<String> regression = post(restartPort, "/api/v1/groups/readers/offsets", CLIENT_TOKEN,
                "{\"topic\":\"invoices\",\"offsets\":[{\"partition\":0,\"offset\":6}]}");
        assertEquals(409, regression.statusCode(), regression.body());
    }

    private void createInvoicesAndStop(int partitions) throws Exception {

        Started first = startListening();
        int port = first.port();

        HttpResponse<String> created = post(port, "/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"invoices\",\"partitions\":" + partitions + ",\"owner\":\"billing\"}");

        assertEquals(201, created.statusCode(), created.body());

        first.process().destroyForcibly();
        exitCode(first);
    }

    @Test
    void shouldStartWithADamagedPartitionQuarantinedAndKeepIt() throws Exception {

        createInvoicesAndStop(3);

        Path log = onlyTopicDirectory().resolve("2").resolve("partition.log");
        byte[] damaged = {0x7f, 0x7f, 0x7f, 0x7f, 1, 2, 3};
        Files.write(log, damaged);

        Started second = startListening();
        int port = second.port();

        assertTrue(second.text().contains("Partition invoices/2 is quarantined: The frame length is impossible "
                + "at byte 0; the log is left unchanged"), second.text());
        assertTrue(second.text().contains("Partition logs opened: 3"), second.text());
        assertTrue(second.text().contains("1 partitions are quarantined"), second.text());
        assertEquals(200, get(port, "/api/v1/topics/invoices", CLIENT_TOKEN).statusCode());

        HttpResponse<String> health = get(port, "/broker/health", null);
        assertEquals(200, health.statusCode());
        assertEquals("{\"status\":\"DEGRADED\",\"unavailablePartitions\":1}", health.body());
        assertArrayEquals(damaged, Files.readAllBytes(log));
    }

    @Test
    void shouldExitWithCodeThreeForAnInvalidPartitionDirectoryAndKeepIt() throws Exception {

        createInvoicesAndStop(2);

        Path stray = Files.write(onlyTopicDirectory().resolve("0").resolve("partition.log.old"), new byte[] {9});

        Started broker = launch(validEnvironment(FreePorts.next()));

        assertEquals(3, exitCode(broker));
        assertTrue(broker.text().strip().endsWith(
                "Broker storage could not be opened: A partition directory of a topic is not valid"), broker.text());
        assertFalse(broker.text().contains("Broker listening"), broker.text());
        assertArrayEquals(new byte[] {9}, Files.readAllBytes(stray));
        assertDoesNotThrow(() -> StorageRoot.open(data()).close());
    }
}
