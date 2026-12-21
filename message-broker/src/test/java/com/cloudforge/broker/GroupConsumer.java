package com.cloudforge.broker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * The documented consumer loop as a process of its own: fetch from
 * the committed offset, process every record, then commit the next
 * offset, until the log end is reached.
 *
 * <p>Processing appends the event ID to a file of attempts, and to a
 * file of effects unless the event ID is already there. The line in
 * the effects file is the effect and the note that it happened, so
 * both exist or neither.
 *
 * <p>The process can end itself without any cleanup at a chosen
 * point, as a crash would.
 */
final class GroupConsumer {

    static final int CRASHED = 9;

    static final int BATCH_RECORDS = 4;

    /** Where the consumer ends itself. */
    enum Crash {
        NEVER,
        /** Before the record with the given offset is processed. */
        BEFORE_PROCESSING,
        /** After the record with the given offset is processed, before its batch is committed. */
        AFTER_PROCESSING,
        /** After the batch that holds the given offset is committed. */
        AFTER_COMMIT
    }

    /** Whether the loop commits after processing, as it must, or before, which loses records. */
    enum Order {
        PROCESS_THEN_COMMIT,
        COMMIT_THEN_PROCESS
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String base;
    private final String token;
    private final String group;
    private final Path attempts;
    private final Path effects;
    private final Order order;
    private final Crash crash;
    private final long crashOffset;
    private final Set<String> applied;

    private GroupConsumer(String base, String token, String group, Path directory, Order order, Crash crash,
                          long crashOffset) throws IOException {
        this.base = base;
        this.token = token;
        this.group = group;
        this.attempts = attempts(directory, group);
        this.effects = effects(directory, group);
        this.order = order;
        this.crash = crash;
        this.crashOffset = crashOffset;
        this.applied = Files.exists(effects) ? new HashSet<>(Files.readAllLines(effects)) : new HashSet<>();
    }

    static Path attempts(Path directory, String group) {
        return directory.resolve(group + ".attempts");
    }

    static Path effects(Path directory, String group) {
        return directory.resolve(group + ".effects");
    }

    /** Arguments: port, group, directory of the files, order, crash point, crash offset. The token is in TOKEN. */
    public static void main(String[] args) throws Exception {
        new GroupConsumer("http://127.0.0.1:" + args[0], System.getenv("TOKEN"), args[1], Path.of(args[2]),
                Order.valueOf(args[3]), Crash.valueOf(args[4]), Long.parseLong(args[5])).consume();
    }

    private void consume() throws Exception {

        long offset = committed();

        while (true) {

            JsonNode batch = send(request("/api/v1/topics/orders/partitions/0/records?offset=" + offset
                    + "&maxRecords=" + BATCH_RECORDS).GET().build());
            long next = batch.get("nextOffset").asLong();

            if (next == offset) {
                return;
            }

            if (order == Order.COMMIT_THEN_PROCESS) {
                commit(next);
            }

            for (JsonNode record : batch.get("records")) {
                long current = record.get("offset").asLong();
                crashAt(Crash.BEFORE_PROCESSING, current);
                process(record.get("eventId").asText());
                crashAt(Crash.AFTER_PROCESSING, current);
            }

            if (order == Order.PROCESS_THEN_COMMIT) {
                commit(next);
            }

            if (crash == Crash.AFTER_COMMIT && crashOffset >= offset && crashOffset < next) {
                Runtime.getRuntime().halt(CRASHED);
            }

            offset = next;
        }
    }

    private void crashAt(Crash point, long offset) {
        if (crash == point && crashOffset == offset) {
            Runtime.getRuntime().halt(CRASHED);
        }
    }

    private void process(String eventId) throws IOException {
        append(attempts, eventId);
        if (applied.add(eventId)) {
            append(effects, eventId);
        }
    }

    private static void append(Path file, String line) throws IOException {
        Files.write(file, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    private long committed() throws Exception {
        for (JsonNode entry : send(request("/api/v1/groups/" + group + "/offsets?topic=orders").GET().build())
                .get("offsets")) {
            if (entry.get("partition").asInt() == 0) {
                return entry.get("offset").asLong();
            }
        }
        return 0;
    }

    private void commit(long offset) throws Exception {
        send(request("/api/v1/groups/" + group + "/offsets").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"topic\":\"orders\",\"offsets\":[{\"partition\":0,"
                        + "\"offset\":" + offset + "}]}")).build());
    }

    private HttpRequest.Builder request(String target) {
        return HttpRequest.newBuilder(URI.create(base + target)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token);
    }

    private JsonNode send(HttpRequest request) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("The broker answered " + response.statusCode());
        }
        return JSON.readTree(response.body());
    }
}
