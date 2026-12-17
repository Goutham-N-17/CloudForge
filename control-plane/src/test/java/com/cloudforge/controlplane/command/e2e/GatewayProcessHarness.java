package com.cloudforge.controlplane.command.e2e;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Runs the packaged gateway as a separate process for one test.
 *
 * Inherited CLOUDFORGE_ variables and Java options are removed, so
 * the process sees only the settings of the test.
 */
final class GatewayProcessHarness implements AutoCloseable {

    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(30);

    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(15);

    private final Path gatewayJar;

    private final Path outputFile;

    private final int port;

    private final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    private Process process;

    GatewayProcessHarness(Path gatewayJar, Path workspace, int port) throws IOException {
        this.gatewayJar = Objects.requireNonNull(gatewayJar);
        this.port = port;
        Files.createDirectories(workspace);
        this.outputFile = workspace.resolve("gateway-" + port + ".log");
    }

    static Path resolveGatewayJar() {

        String configured = System.getProperty("cloudforge.e2e.gateway.jar");

        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException(
                    "Set cloudforge.e2e.gateway.jar to the freshly built gateway JAR");
        }

        return Path.of(configured).toAbsolutePath().normalize();
    }

    /** Starts the gateway and waits until its health endpoint answers. */
    synchronized void start(Map<String, String> settings) throws IOException, InterruptedException {

        if (process != null) {
            throw new IllegalStateException("Gateway process harness is single-use");
        }

        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-jar");
        command.add(gatewayJar.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        var environment = builder.environment();

        environment.keySet().removeIf(key -> key.startsWith("CLOUDFORGE_"));
        environment.remove("JAVA_TOOL_OPTIONS");
        environment.remove("JDK_JAVA_OPTIONS");
        environment.remove("_JAVA_OPTIONS");
        environment.putAll(settings);
        environment.put("CLOUDFORGE_GATEWAY_PORT", Integer.toString(port));

        builder.redirectErrorStream(true);
        builder.redirectOutput(outputFile.toFile());

        process = builder.start();
        process.getOutputStream().close();

        long deadline = System.nanoTime() + STARTUP_TIMEOUT.toNanos();

        while (healthStatus() != 200) {
            if (!process.isAlive()) {
                throw new AssertionError("Gateway stopped during start: " + output());
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Gateway did not start: " + output());
            }
            Thread.sleep(100);
        }
    }

    URI uri(String target) {
        return URI.create("http://127.0.0.1:" + port + target);
    }

    int port() {
        return port;
    }

    String output() {
        try {
            return Files.exists(outputFile) ? Files.readString(outputFile, StandardCharsets.UTF_8) : "";
        } catch (IOException exception) {
            return "";
        }
    }

    /** Number of output lines that contain the text. */
    long count(String text) {
        return output().lines().filter(line -> line.contains(text)).count();
    }

    /** Waits until at least the given number of output lines contain the text. */
    void awaitOutput(String text, long times, Duration timeout) throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (count(text) < times) {
            if (!process.isAlive()) {
                throw new AssertionError("Gateway stopped: " + output());
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Gateway did not log '" + text + "' " + times + " times: " + output());
            }
            Thread.sleep(50);
        }
    }

    boolean isAlive() {
        return process != null && process.isAlive();
    }

    private int healthStatus() {
        try {
            return http.send(HttpRequest.newBuilder(uri("/gateway/health"))
                            .timeout(Duration.ofSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException exception) {
            return -1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    /** Stops the gateway with SIGTERM, and forcibly if it does not end. */
    @Override
    public synchronized void close() throws InterruptedException {

        if (process == null || !process.isAlive()) {
            return;
        }

        process.destroy();

        if (!process.waitFor(SHUTDOWN_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor(SHUTDOWN_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        }
    }
}
