package com.cloudforge.broker;

import com.cloudforge.broker.config.BrokerConfig;
import com.cloudforge.broker.config.SyncPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Measures the packaged broker over HTTP: publishing with 1 and 4
 * partitions, 1, 4 and 16 producers and both sync policies, batches,
 * fetching, offset commits, disk growth and the start after a kill.
 *
 * <p>Runs only with cloudforge.broker.benchmark=true, through
 * scripts/benchmark-broker.sh. Results are printed as lines that start
 * with BENCHMARK. There are no performance thresholds; the run fails
 * when a request fails or the stored records do not match the answers.
 */
@EnabledIfSystemProperty(named = "cloudforge.broker.benchmark", matches = "true")
@Timeout(value = 3_600, unit = TimeUnit.SECONDS)
class BrokerBenchmarkTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Duration WARMUP =
            Duration.ofSeconds(Integer.getInteger("cloudforge.benchmark.warmup-seconds", 3));
    private static final Duration MEASURE =
            Duration.ofSeconds(Integer.getInteger("cloudforge.benchmark.seconds", 10));
    private static final int REPEATS = Integer.getInteger("cloudforge.benchmark.repeats", 3);

    private static final int VALUE_BYTES = 1_024;
    private static final int BATCH_RECORDS = 100;
    private static final int FETCH_RECORDS = 100;

    /** Records on every partition for the fetch, commit and start measurements. */
    private static final int STORED_PER_PARTITION =
            Integer.getInteger("cloudforge.benchmark.stored-records", 100_000);

    private static final Pattern OPENED =
            Pattern.compile("Partition logs opened: \\d+ with \\d+ offset index entries in (\\d+) ms");

    @TempDir
    Path temporary;

    private int directories;

    /** One request of a client thread; returns the records it moved. */
    private interface Request {
        int send(HttpClient client, int thread, int sequence) throws Exception;
    }

    private record Run(long requests, long records, long warmupRecords, double seconds, long[] latencies) {

        double recordsPerSecond() {
            return records / seconds;
        }

        double percentileMillis(double percentile) {
            int index = (int) Math.ceil(percentile / 100.0 * latencies.length) - 1;
            return latencies[Math.max(0, index)] / 1_000_000.0;
        }
    }

    private static void print(String format, Object... values) {
        System.out.println("BENCHMARK " + String.format(Locale.ROOT, format, values));
    }

    @Test
    void shouldMeasureThePackagedBroker() throws Exception {

        print("environment: processors=%d java=%s value_bytes=%d warmup_s=%d measure_s=%d repeats=%d file_system=%s",
                Runtime.getRuntime().availableProcessors(), System.getProperty("java.version"), VALUE_BYTES,
                WARMUP.toSeconds(), MEASURE.toSeconds(), REPEATS, Files.getFileStore(temporary).type());

        for (SyncPolicy sync : SyncPolicy.values()) {
            for (int partitions : new int[] {1, 4}) {
                for (int producers : new int[] {1, 4, 16}) {
                    publish(sync, partitions, producers, 1);
                }
            }
            publish(sync, 4, 4, BATCH_RECORDS);
        }

        measureStoredRecords();
    }

    // ========================================================
    // Publishing
    // ========================================================

    private void publish(SyncPolicy sync, int partitions, int producers, int batch) throws Exception {

        List<Run> runs = new ArrayList<>();
        String label = "publish: sync=" + sync.configName() + " partitions=" + partitions + " producers=" + producers
                + " records_per_request=" + batch;

        for (int repeat = 0; repeat < REPEATS; repeat++) {

            Path directory = newDirectory();

            try (BrokerProcess broker = BrokerProcess.start(directory, List.of(),
                    Map.of(BrokerConfig.SYNC, sync.configName()), 0)) {

                broker.createOrders(partitions);
                HttpRequest[] requests = new HttpRequest[producers];
                for (int producer = 0; producer < producers; producer++) {
                    requests[producer] = publishRequest(broker, producer % partitions, batch, producer);
                }

                Run run = measure(producers, (client, thread, sequence) -> {
                    HttpResponse<Void> answer = client.send(requests[thread], HttpResponse.BodyHandlers.discarding());
                    assertEquals(200, answer.statusCode());
                    return batch;
                });
                runs.add(run);

                long stored = 0;
                for (int partition = 0; partition < partitions; partition++) {
                    stored += logEnd(broker, partition);
                }
                assertEquals(run.records() + run.warmupRecords(), stored, "Every answered record is stored once");

                long fileBytes = logBytes(directory);
                if (repeat == 0) {
                    print("%s run_disk: records=%d log_bytes=%d bytes_per_record=%.1f", label, stored, fileBytes,
                            fileBytes / (double) stored);
                }
            }
            delete(directory);
        }

        summarize(label, runs);
    }

    /** One request with records of random bytes; every producer has its own partition while there are enough. */
    private static HttpRequest publishRequest(BrokerProcess broker, int partition, int batch, int seed) {

        Random random = new Random(seed);
        StringBuilder body = new StringBuilder("{\"partition\":" + partition + ",\"records\":[");

        for (int i = 0; i < batch; i++) {
            byte[] value = new byte[VALUE_BYTES];
            random.nextBytes(value);
            body.append(i == 0 ? "" : ",").append("{\"value\":\"")
                    .append(Base64.getEncoder().encodeToString(value)).append("\"}");
        }

        return request(broker, "/api/v1/topics/orders/records").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.append("]}").toString())).build();
    }

    // ========================================================
    // Fetching, commits and start
    // ========================================================

    private void measureStoredRecords() throws Exception {

        int partitions = 4;
        Path directory = newDirectory();
        Map<String, String> settings = Map.of(BrokerConfig.SYNC, "os");

        try (BrokerProcess broker = BrokerProcess.start(directory, List.of(), settings, 0)) {
            broker.createOrders(partitions);
            HttpClient client = client();
            for (int partition = 0; partition < partitions; partition++) {
                HttpRequest request = publishRequest(broker, partition, BATCH_RECORDS, partition);
                for (int sent = 0; sent < STORED_PER_PARTITION; sent += BATCH_RECORDS) {
                    assertEquals(200, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
                }
            }
            for (int consumers : new int[] {1, 4, 8}) {
                fetch(broker, partitions, consumers);
            }
            broker.kill();
        }

        long bytes = logBytes(directory);
        List<Double> starts = new ArrayList<>();
        List<Double> opens = new ArrayList<>();

        for (int repeat = 0; repeat < REPEATS; repeat++) {
            long started = System.nanoTime();
            try (BrokerProcess broker = BrokerProcess.start(directory, List.of(), settings, 0)) {
                starts.add((System.nanoTime() - started) / 1_000_000.0);
                Matcher opened = OPENED.matcher(broker.output());
                assertTrue(opened.find(), broker.output());
                opens.add(Double.parseDouble(opened.group(1)));
                for (int partition = 0; partition < partitions; partition++) {
                    assertEquals(STORED_PER_PARTITION, logEnd(broker, partition));
                }
                broker.kill();
            }
        }

        print("restart: after=SIGKILL records=%d log_bytes=%d start_to_listening_ms=%s logs_checked_ms=%s",
                (long) partitions * STORED_PER_PARTITION, bytes, medianAndRange(starts), medianAndRange(opens));
        print("disk: payload_bytes=%d log_bytes=%d overhead_bytes_per_record=%.1f",
                (long) partitions * STORED_PER_PARTITION * VALUE_BYTES, bytes,
                bytes / (double) (partitions * STORED_PER_PARTITION) - VALUE_BYTES);

        try (BrokerProcess broker = BrokerProcess.start(directory)) {
            commit(broker);
        }
        delete(directory);
    }

    /** Every consumer reads a partition from its start to its end again and again. */
    private void fetch(BrokerProcess broker, int partitions, int consumers) throws Exception {

        List<Run> runs = new ArrayList<>();
        int batches = STORED_PER_PARTITION / FETCH_RECORDS;

        for (int repeat = 0; repeat < REPEATS; repeat++) {
            runs.add(measure(consumers, (client, thread, sequence) -> {
                long offset = (long) (sequence % batches) * FETCH_RECORDS;
                HttpResponse<byte[]> answer = client.send(request(broker, "/api/v1/topics/orders/partitions/"
                        + thread % partitions + "/records?offset=" + offset + "&maxRecords=" + FETCH_RECORDS).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, answer.statusCode());
                assertTrue(answer.body().length > FETCH_RECORDS * VALUE_BYTES);
                return FETCH_RECORDS;
            }));
        }

        summarize("fetch: partitions=" + partitions + " consumers=" + consumers + " records_per_request="
                + FETCH_RECORDS, runs);
    }

    /** One group commits a growing offset; every commit is forced. */
    private void commit(BrokerProcess broker) throws Exception {

        List<Run> runs = new ArrayList<>();
        int[] next = {0};

        for (int repeat = 0; repeat < REPEATS; repeat++) {
            runs.add(measure(1, (client, thread, sequence) -> {
                HttpResponse<Void> answer = client.send(request(broker, "/api/v1/groups/benchmark/offsets")
                        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(
                                "{\"topic\":\"orders\",\"offsets\":[{\"partition\":0,\"offset\":" + ++next[0] + "}]}"))
                        .build(), HttpResponse.BodyHandlers.discarding());
                assertEquals(200, answer.statusCode());
                return 1;
            }));
        }

        summarize("commit: consumers=1 forced=true", runs);
    }

    // ========================================================
    // Measurement
    // ========================================================

    private Run measure(int threads, Request request) throws Exception {
        Run warmup = load(threads, request, WARMUP, 0);
        return load(threads, request, MEASURE, warmup.records());
    }

    private Run load(int threads, Request request, Duration duration, long warmupRecords) throws Exception {

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Future<long[]>> futures = new ArrayList<>();
        long started = System.nanoTime();
        long deadline = started + duration.toNanos();

        try {
            for (int index = 0; index < threads; index++) {
                int thread = index;
                futures.add(executor.submit(() -> {
                    HttpClient client = client();
                    long[] latencies = new long[1_024];
                    int requests = 0;
                    long records = 0;
                    while (System.nanoTime() < deadline) {
                        long sent = System.nanoTime();
                        records += request.send(client, thread, requests);
                        long latency = System.nanoTime() - sent;
                        // The first place holds the records, the others the latencies.
                        if (requests + 1 == latencies.length) {
                            latencies = Arrays.copyOf(latencies, latencies.length * 2);
                        }
                        latencies[++requests] = latency;
                    }
                    latencies[0] = records;
                    return Arrays.copyOf(latencies, requests + 1);
                }));
            }

            long records = 0;
            List<long[]> results = new ArrayList<>();
            for (Future<long[]> future : futures) {
                long[] result = future.get(duration.toSeconds() + 60, TimeUnit.SECONDS);
                records += result[0];
                results.add(Arrays.copyOfRange(result, 1, result.length));
            }
            double seconds = (System.nanoTime() - started) / 1_000_000_000.0;
            long[] latencies = results.stream().flatMapToLong(Arrays::stream).sorted().toArray();
            return new Run(latencies.length, records, warmupRecords, seconds, latencies);

        } finally {
            executor.shutdownNow();
        }
    }

    /** Prints the run with the median throughput and the range of all runs. */
    private static void summarize(String label, List<Run> runs) {

        List<Run> sorted = runs.stream().sorted(Comparator.comparingDouble(Run::recordsPerSecond)).toList();
        Run median = sorted.get(sorted.size() / 2);

        print("%s requests=%d errors=0 records_per_second=%.1f range=%.1f-%.1f mib_per_second=%.2f"
                        + " p50_ms=%.3f p95_ms=%.3f p99_ms=%.3f",
                label, median.requests(), median.recordsPerSecond(), sorted.get(0).recordsPerSecond(),
                sorted.get(sorted.size() - 1).recordsPerSecond(),
                label.startsWith("commit") ? 0.0 : median.recordsPerSecond() * VALUE_BYTES / (1024 * 1024),
                median.percentileMillis(50), median.percentileMillis(95), median.percentileMillis(99));
    }

    private static String medianAndRange(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        return String.format(Locale.ROOT, "%.0f(%.0f-%.0f)", sorted.get(sorted.size() / 2), sorted.get(0),
                sorted.get(sorted.size() - 1));
    }

    // ========================================================
    // Broker access and files
    // ========================================================

    private static HttpClient client() {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    private static HttpRequest.Builder request(BrokerProcess broker, String target) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + broker.port() + target))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + BrokerProcess.CLIENT_TOKEN);
    }

    private static long logEnd(BrokerProcess broker, int partition) throws Exception {
        JsonNode body = JSON.readTree(broker.get("/api/v1/topics/orders/partitions/" + partition
                + "/records?offset=0&maxRecords=1").body());
        return body.get("logEndOffset").asLong();
    }

    private Path newDirectory() throws IOException {
        return Files.createDirectory(temporary.resolve("run-" + directories++));
    }

    private static long logBytes(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory.resolve("data").resolve("topics"))) {
            long bytes = 0;
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                bytes += Files.size(file);
            }
            return bytes;
        }
    }

    /** Frees the disk before the next run; everything in the directory was written by this test. */
    private static void delete(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }
}
