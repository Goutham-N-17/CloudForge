package com.cloudforge.broker;

import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.config.BrokerConfig;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The broker as a separate process on a data directory of a test, with one client named shop. */
final class BrokerProcess implements AutoCloseable {

    static final String ADMIN_TOKEN = "crash-test-admin-token";
    static final String CLIENT_TOKEN = "crash-test-shop-token";

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Process process;
    private final Path output;
    private final int port;

    private BrokerProcess(Process process, Path output, int port) {
        this.process = process;
        this.output = output;
        this.port = port;
    }

    static BrokerProcess start(Path directory) throws Exception {
        return start(directory, List.of(), Map.of(), 0);
    }

    /**
     * Starts a broker and waits until it listens.
     *
     * @param fileKib largest file the process may write in KiB, set as
     *                a limit of the operating system, or 0 for none
     */
    static BrokerProcess start(Path directory, List<String> options, Map<String, String> settings, int fileKib)
            throws Exception {

        for (int attempt = 1; ; attempt++) {

            BrokerProcess broker = launch(directory, options, settings, fileKib, FreePorts.next());
            String expected = "Broker listening on 127.0.0.1:" + broker.port;

            if (!broker.waitForOutput(expected) && attempt < FreePorts.BIND_ATTEMPTS
                    && FreePorts.wasTaken(broker.output(), broker.port)) {
                continue;
            }

            broker.awaitOutput(expected);
            return broker;
        }
    }

    private static BrokerProcess launch(Path directory, List<String> options, Map<String, String> settings,
                                        int fileKib, int port) throws IOException {

        List<String> command = new ArrayList<>();
        if (fileKib > 0) {
            command.addAll(List.of("bash", "-c", "ulimit -f " + fileKib + " && exec \"$@\"", "bash"));
        }
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(options);
        command.addAll(program());

        Path output = Files.createTempFile(directory, "broker-", ".log");
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile());
        Map<String, String> environment = builder.environment();
        environment.keySet().removeIf(key -> key.startsWith("CLOUDFORGE_"));
        environment.put(BrokerConfig.DATA_DIR, directory.resolve("data").toString());
        environment.put(BrokerConfig.PORT, String.valueOf(port));
        environment.put(BrokerConfig.ADMIN_TOKEN_HASH, TokenHash.of(ADMIN_TOKEN).hex());
        environment.put(BrokerConfig.CLIENTS, "shop=" + TokenHash.of(CLIENT_TOKEN).hex());
        environment.putAll(settings);

        return new BrokerProcess(builder.start(), output, port);
    }

    /** The packaged broker when cloudforge.broker.jar names it, as in the benchmark, else the classes under test. */
    private static List<String> program() {
        String jar = System.getProperty("cloudforge.broker.jar");
        return jar != null ? List.of("-jar", jar)
                : List.of("-cp", System.getProperty("java.class.path"), BrokerApplication.class.getName());
    }

    int port() {
        return port;
    }

    String output() throws IOException {
        return Files.readString(output);
    }

    void awaitOutput(String expected) throws Exception {
        assertTrue(waitForOutput(expected), "Missing \"" + expected + "\" in: " + output());
    }

    /** Waits until the output contains the text, the process ends or the time runs out. */
    private boolean waitForOutput(String expected) throws Exception {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (!output().contains(expected) && process.isAlive() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        return output().contains(expected);
    }

    /** Ends the process with SIGKILL. */
    void kill() throws InterruptedException {
        process.destroyForcibly();
        assertTrue(process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS), "The broker did not exit");
    }

    /** Asks the process to stop with SIGTERM and returns its exit code. */
    int terminate() throws InterruptedException {
        process.destroy();
        assertTrue(process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS), "The broker did not exit");
        return process.exitValue();
    }

    @Override
    public void close() throws InterruptedException {
        process.destroyForcibly();
        process.waitFor(30, TimeUnit.SECONDS);
    }

    HttpResponse<String> get(String target) throws IOException, InterruptedException {
        return client.send(request(target, CLIENT_TOKEN).build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> post(String target, String token, String body) throws IOException, InterruptedException {
        return client.send(request(target, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    void createOrders(int partitions) throws Exception {
        HttpResponse<String> created = post("/api/v1/topics", ADMIN_TOKEN,
                "{\"name\":\"orders\",\"partitions\":" + partitions + ",\"owner\":\"shop\"}");
        assertEquals(201, created.statusCode(), created.body());
    }

    HttpResponse<String> publish(int partition, String eventId, String base64Value)
            throws IOException, InterruptedException {
        return post("/api/v1/topics/orders/records", CLIENT_TOKEN, "{\"partition\":" + partition
                + ",\"records\":[{\"eventId\":\"" + eventId + "\",\"value\":\"" + base64Value + "\"}]}");
    }

    private HttpRequest.Builder request(String target, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + target))
                .timeout(TIMEOUT).header("Authorization", "Bearer " + token);
    }
}
