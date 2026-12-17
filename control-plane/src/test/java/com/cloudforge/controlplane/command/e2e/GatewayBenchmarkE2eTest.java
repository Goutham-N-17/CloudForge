package com.cloudforge.controlplane.command.e2e;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Measures the packaged gateway against two real nginx workloads:
 * the same load sent directly to one backend and through the
 * gateway in round robin, active-backup and with a rate limit, and
 * the time the gateway needs to leave a failed primary and to
 * return to it.
 *
 * Runs only with cloudforge.e2e.benchmark=true, through
 * scripts/benchmark-gateway.sh. Results are printed as lines that
 * start with BENCHMARK.
 */
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(named = "cloudforge.e2e.benchmark", matches = "true")
@Timeout(value = 900, unit = TimeUnit.SECONDS)
class GatewayBenchmarkE2eTest extends GatewayE2eSupport {

    private static final int CONCURRENCY = Integer.getInteger("cloudforge.benchmark.concurrency", 16);

    private static final Duration WARMUP =
            Duration.ofSeconds(Integer.getInteger("cloudforge.benchmark.warmup-seconds", 5));

    private static final Duration MEASURE =
            Duration.ofSeconds(Integer.getInteger("cloudforge.benchmark.seconds", 20));

    /** The limit refills at this share of the measured round-robin rate. */
    private static final double LIMIT_SHARE = 0.25;

    private static final int LIMIT_MINIMUM = 10;

    // Tolerances agreed before the benchmark runs; see docs/BENCHMARKS.md.

    /** Round robin may differ by one request between two backends. */
    private static final long ROUND_ROBIN_MAX_DIFFERENCE = 1;

    /** The limiter must accept at least this share of its upper bound under overload. */
    private static final double LIMIT_MIN_SHARE_OF_BOUND = 0.90;

    /** Three failed probes, one interval and one timeout of margin, with default probes. */
    private static final long FAILOVER_MAX_MILLIS = 4_500;

    /** Two successful probes and one interval of margin, with default probes. */
    private static final long RECOVERY_MAX_MILLIS = 3_000;

    /** Result of one measured run. */
    private record Run(
            String mode,
            long requests,
            long ok,
            long limited,
            long errors,
            double seconds,
            long[] latenciesNanos
    ) {

        double perSecond() {
            return requests / seconds;
        }

        double percentileMillis(double percentile) {

            if (latenciesNanos.length == 0) {
                return 0;
            }

            int index = (int) Math.ceil(percentile / 100.0 * latenciesNanos.length) - 1;

            return latenciesNanos[Math.max(0, index)] / 1_000_000.0;
        }
    }

    @Test
    void shouldMeasureDirectAndGatewayModes() throws Exception {

        enroll("a");

        Workload first = deployRunning("web");
        Workload second = deployRunning("web");

        print("environment: processors=" + Runtime.getRuntime().availableProcessors()
                + " java=" + System.getProperty("java.version")
                + " concurrency=" + CONCURRENCY
                + " warmup_s=" + WARMUP.toSeconds()
                + " measure_s=" + MEASURE.toSeconds()
                + " request=GET / of nginx:alpine over HTTP/1.1 keep-alive");

        List<Run> runs = new ArrayList<>();

        // 1. Direct to one backend.
        runs.add(measure("direct", URI.create("http://127.0.0.1:" + first.hostPort() + "/?e2e=bench-direct")));

        // 2. Round robin without a limit.
        GatewayProcessHarness roundRobin = startGateway(Map.of("CLOUDFORGE_GATEWAY_RATE_CAPACITY", "0"));
        awaitHealthy(roundRobin, first, 1);
        awaitHealthy(roundRobin, second, 1);
        runs.add(measure("round-robin", roundRobin.uri("/apps/" + fixture + "/web/?e2e=bench-rr")));
        roundRobin.close();
        long[] roundRobinShares = printDistribution("round-robin", first, second, "e2e=bench-rr");

        // 3. Active-backup without a limit.
        GatewayProcessHarness activeBackup = startGateway(Map.of(
                "CLOUDFORGE_GATEWAY_BALANCING", "active-backup",
                "CLOUDFORGE_GATEWAY_RATE_CAPACITY", "0"));
        awaitHealthy(activeBackup, first, 1);
        awaitHealthy(activeBackup, second, 1);
        runs.add(measure("active-backup", activeBackup.uri("/apps/" + fixture + "/web/?e2e=bench-ab")));
        activeBackup.close();
        long[] activeBackupShares = printDistribution("active-backup", first, second, "e2e=bench-ab");

        // 4. Round robin with a rate limit; all requests come from one
        // client. The limit is a share of the rate measured in round
        // robin, so the client always offers more than the limit allows.
        Run roundRobinRun = runs.get(1);
        int limitPerSecond = Math.max(LIMIT_MINIMUM, (int) Math.round(roundRobinRun.perSecond() * LIMIT_SHARE));
        int limitCapacity = limitPerSecond;
        GatewayProcessHarness limited = startGateway(Map.of(
                "CLOUDFORGE_GATEWAY_RATE_CAPACITY", Integer.toString(limitCapacity),
                "CLOUDFORGE_GATEWAY_RATE_PER_SECOND", Integer.toString(limitPerSecond)));
        awaitHealthy(limited, first, 1);
        awaitHealthy(limited, second, 1);
        Run limitedRun = measure("rate-limited", limited.uri("/apps/" + fixture + "/web/?e2e=bench-limit"),
                Duration.ZERO);
        runs.add(limitedRun);
        limited.close();

        for (Run run : runs) {
            print(String.format(Locale.ROOT,
                    "run: mode=%s requests=%d ok=%d limited_429=%d errors=%d requests_per_second=%.1f"
                            + " p50_ms=%.3f p95_ms=%.3f p99_ms=%.3f",
                    run.mode(), run.requests(), run.ok(), run.limited(), run.errors(), run.perSecond(),
                    run.percentileMillis(50), run.percentileMillis(95), run.percentileMillis(99)));
        }

        // The bucket starts full, so a run without warmup may accept
        // the capacity plus the refill of its whole duration.
        double allowed = limitCapacity + limitPerSecond * limitedRun.seconds();
        print(String.format(Locale.ROOT,
                "limiter: capacity=%d per_second=%d accepted=%d refused=%d upper_bound=%.0f accepted_share_of_bound=%.4f",
                limitCapacity, limitPerSecond, limitedRun.ok(), limitedRun.limited(), allowed,
                limitedRun.ok() / allowed));

        for (Run run : runs.subList(0, 3)) {
            assertEquals(0, run.errors(), run.mode());
            assertEquals(run.requests(), run.ok(), run.mode());
        }

        assertEquals(0, limitedRun.errors(), "rate-limited");
        assertEquals(limitedRun.requests(), limitedRun.ok() + limitedRun.limited(), "rate-limited");
        assertTrue(limitedRun.ok() <= allowed, "accepted " + limitedRun.ok() + " above " + allowed);
        assertTrue(limitedRun.limited() > 0, "no request was limited");
        assertTrue(limitedRun.ok() >= LIMIT_MIN_SHARE_OF_BOUND * allowed,
                "accepted " + limitedRun.ok() + " below " + LIMIT_MIN_SHARE_OF_BOUND + " of " + allowed);

        assertTrue(Math.abs(roundRobinShares[0] - roundRobinShares[1]) <= ROUND_ROBIN_MAX_DIFFERENCE,
                "round robin split " + roundRobinShares[0] + " and " + roundRobinShares[1]);
        assertEquals(0, activeBackupShares[1], "active-backup sent requests to the backup");

        measureFailover(first, second);
    }

    /**
     * Pauses the primary under load with the default probe settings
     * and records how long the gateway needs to leave it and to come
     * back, and how many requests failed meanwhile.
     */
    private void measureFailover(Workload primary, Workload backup) throws Exception {

        GatewayProcessHarness gateway = startGateway(Map.of(
                "CLOUDFORGE_GATEWAY_BALANCING", "active-backup",
                "CLOUDFORGE_GATEWAY_RATE_CAPACITY", "0",
                "CLOUDFORGE_GATEWAY_HEALTH_INTERVAL_MS", "1000",
                "CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS", "500",
                "CLOUDFORGE_GATEWAY_REQUEST_TIMEOUT_MS", "2000"));
        awaitHealthy(gateway, primary, 1);
        awaitHealthy(gateway, backup, 1);

        URI target = gateway.uri("/apps/" + fixture + "/web/?e2e=bench-failover");
        ExecutorService load = Executors.newFixedThreadPool(4);
        CountDownLatch stop = new CountDownLatch(1);
        List<Future<long[]>> workers = new ArrayList<>();

        for (int index = 0; index < 4; index++) {
            workers.add(load.submit(() -> {
                HttpClient client = client();
                long ok = 0;
                long failed = 0;
                while (stop.getCount() > 0) {
                    try {
                        int status = client.send(HttpRequest.newBuilder(target)
                                        .timeout(Duration.ofSeconds(5)).GET().build(),
                                HttpResponse.BodyHandlers.discarding()).statusCode();
                        if (status == 200) {
                            ok++;
                        } else {
                            failed++;
                        }
                    } catch (IOException exception) {
                        failed++;
                    }
                }
                return new long[] {ok, failed};
            }));
        }

        try {
            Thread.sleep(2_000);

            long paused = System.nanoTime();
            pause(primary);
            gateway.awaitOutput(unhealthy(primary), 1, GATEWAY_TIMEOUT);
            long detected = System.nanoTime();

            Thread.sleep(3_000);

            long resumed = System.nanoTime();
            unpause(primary);
            awaitHealthy(gateway, primary, 2);
            long recovered = System.nanoTime();

            Thread.sleep(2_000);
            stop.countDown();

            long ok = 0;
            long failed = 0;

            for (Future<long[]> worker : workers) {
                long[] counts = worker.get(60, TimeUnit.SECONDS);
                ok += counts[0];
                failed += counts[1];
            }

            print(String.format(Locale.ROOT,
                    "failover: probe_interval_ms=1000 probe_timeout_ms=500 failures=3 successes=2"
                            + " unhealthy_after_pause_ms=%d healthy_after_unpause_ms=%d"
                            + " requests_ok=%d requests_failed=%d",
                    TimeUnit.NANOSECONDS.toMillis(detected - paused),
                    TimeUnit.NANOSECONDS.toMillis(recovered - resumed),
                    ok, failed));

            assertTrue(TimeUnit.NANOSECONDS.toMillis(detected - paused) <= FAILOVER_MAX_MILLIS,
                    "failover took " + TimeUnit.NANOSECONDS.toMillis(detected - paused) + " ms");
            assertTrue(TimeUnit.NANOSECONDS.toMillis(recovered - resumed) <= RECOVERY_MAX_MILLIS,
                    "recovery took " + TimeUnit.NANOSECONDS.toMillis(recovered - resumed) + " ms");
        } finally {
            stop.countDown();
            load.shutdownNow();
            gateway.close();
        }
    }

    private Run measure(String mode, URI target) throws Exception {
        return measure(mode, target, WARMUP);
    }

    /** Sends GET requests from CONCURRENCY threads, each with its own keep-alive connection. */
    private Run measure(String mode, URI target, Duration warmup) throws Exception {

        if (!warmup.isZero()) {
            load(target, warmup);
        }

        long started = System.nanoTime();
        List<long[]> results = load(target, MEASURE);
        double seconds = (System.nanoTime() - started) / 1_000_000_000.0;

        long ok = 0;
        long limited = 0;
        long errors = 0;
        List<Long> latencies = new ArrayList<>();

        for (long[] result : results) {
            ok += result[0];
            limited += result[1];
            errors += result[2];
            for (int index = 3; index < result.length; index++) {
                latencies.add(result[index]);
            }
        }

        long[] sorted = latencies.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(sorted);

        return new Run(mode, ok + limited + errors, ok, limited, errors, seconds, sorted);
    }

    /**
     * Returns per thread: accepted, refused with 429, errors, then the
     * latency of every request in nanoseconds.
     */
    private List<long[]> load(URI target, Duration duration) throws Exception {

        ExecutorService threads = Executors.newFixedThreadPool(CONCURRENCY);
        List<Future<long[]>> futures = new ArrayList<>();
        long deadline = System.nanoTime() + duration.toNanos();

        try {
            for (int index = 0; index < CONCURRENCY; index++) {
                futures.add(threads.submit(() -> {
                    HttpClient client = client();
                    HttpRequest request = HttpRequest.newBuilder(target)
                            .timeout(Duration.ofSeconds(10)).GET().build();
                    long ok = 0;
                    long limited = 0;
                    long errors = 0;
                    List<Long> latencies = new ArrayList<>();
                    while (System.nanoTime() < deadline) {
                        long sent = System.nanoTime();
                        try {
                            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                            latencies.add(System.nanoTime() - sent);
                            if (status == 200) {
                                ok++;
                            } else if (status == 429) {
                                limited++;
                            } else {
                                errors++;
                            }
                        } catch (IOException exception) {
                            errors++;
                        }
                    }
                    long[] result = new long[3 + latencies.size()];
                    result[0] = ok;
                    result[1] = limited;
                    result[2] = errors;
                    for (int position = 0; position < latencies.size(); position++) {
                        result[3 + position] = latencies.get(position);
                    }
                    return result;
                }));
            }

            List<long[]> results = new ArrayList<>();

            for (Future<long[]> future : futures) {
                results.add(future.get(duration.toSeconds() + 60, TimeUnit.SECONDS));
            }

            return results;
        } finally {
            threads.shutdownNow();
        }
    }

    private long[] printDistribution(String mode, Workload first, Workload second, String tag) throws Exception {

        long toFirst = logged(first, tag);
        long toSecond = logged(second, tag);

        print("distribution: mode=" + mode + " first_backend=" + toFirst + " second_backend=" + toSecond
                + String.format(Locale.ROOT, " first_share=%.4f", toFirst / (double) Math.max(1, toFirst + toSecond)));

        return new long[] {toFirst, toSecond};
    }

    private static HttpClient client() {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    private static void print(String line) {
        System.out.println("BENCHMARK " + line);
    }
}
