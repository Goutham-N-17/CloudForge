package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.Principal;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * The HTTP listener of the broker.
 *
 * <p>Requests run on a bounded pool of platform threads, as in the
 * gateway: the listener of the JDK writes responses inside
 * synchronized methods, so a virtual thread that waits for a slow
 * client would hold its carrier thread.
 *
 * <p>Every request below /api/v1 needs one of a fixed number of
 * permits; without a free permit the broker answers 503 BROKER_BUSY
 * at once instead of queueing work without bound. It then needs a
 * valid bearer token, and only then is the path matched to a
 * resource, so a caller without a token learns nothing about the
 * resources of the broker. The pool has more threads than permits,
 * so health checks and rejections are answered while every permit
 * is in use. A client that does not finish its request headers, does
 * not send its body or does not read its answer is disconnected after
 * a time limit, so it cannot keep a thread or a permit forever.
 *
 * <p>Paths are accepted only when every segment consists of
 * unreserved characters, without percent-encoding and without dot
 * segments. Names of topics and groups never need more.
 */
public final class BrokerServer implements AutoCloseable {

    public static final String HEALTH_PATH = "/broker/health";
    public static final String API_PREFIX = "/api/v1";

    static final String API_METHODS = "GET, POST";

    /** Read once by the JDK, when the first listener of the process is created. */
    static final String NO_DELAY_PROPERTY = "sun.net.httpserver.nodelay";

    /** Seconds; read once by the JDK, when the first listener of the process is created. */
    static final String EXCHANGE_TIMEOUT_PROPERTY = "sun.net.httpserver.maxRspTime";

    /** Longest time from the end of the request headers to the end of the answer. */
    static final Duration EXCHANGE_TIMEOUT = Duration.ofSeconds(60);

    /** Seconds; read once by the JDK, when the first listener of the process is created. */
    static final String HEADER_TIMEOUT_PROPERTY = "sun.net.httpserver.maxReqTime";

    /** Longest time from the first byte of a request to the end of its headers. */
    static final Duration HEADER_TIMEOUT = Duration.ofSeconds(15);

    private static final int BACKLOG = 128;

    /** Threads beyond the permits, for health checks and quick answers. */
    static final int EXTRA_THREADS = 16;

    static final int QUEUE_CAPACITY = 256;

    private static final long IDLE_THREAD_SECONDS = 30;

    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._~-]{1,255}");

    private static final byte[] HEALTH_BODY = "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;
    private final ExecutorService executor;
    private final Semaphore permits;
    private final BrokerAuthenticator authenticator;
    private final ApiDispatcher dispatcher;
    private final ErrorResponses errors;
    private final Consumer<String> log;
    private final Duration shutdownGrace;
    private final LongSupplier unavailablePartitions;
    private final int maxConcurrentRequests;
    private final Optional<MetricsEndpoint> metrics;
    private final BiConsumer<Integer, Duration> apiRequests;

    private BrokerServer(
            HttpServer server,
            ExecutorService executor,
            int maxConcurrentRequests,
            BrokerAuthenticator authenticator,
            ApiDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            LongSupplier unavailablePartitions,
            Optional<MetricsEndpoint> metrics,
            BiConsumer<Integer, Duration> apiRequests
    ) {
        this.server = server;
        this.executor = executor;
        this.maxConcurrentRequests = maxConcurrentRequests;
        this.metrics = metrics;
        this.apiRequests = apiRequests;
        this.permits = new Semaphore(maxConcurrentRequests);
        this.authenticator = authenticator;
        this.dispatcher = dispatcher;
        this.errors = errors;
        this.log = log;
        this.shutdownGrace = shutdownGrace;
        this.unavailablePartitions = unavailablePartitions;
    }

    /** Starts a server whose health never reports unavailable partitions. */
    public static BrokerServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            BrokerAuthenticator authenticator,
            ApiDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace
    ) throws IOException {
        return start(address, maxConcurrentRequests, authenticator, dispatcher, errors, log, shutdownGrace,
                () -> 0);
    }

    /**
     * Starts a server.
     *
     * @param unavailablePartitions the number of partitions that refuse
     *                              appends, read for every health request
     */
    public static BrokerServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            BrokerAuthenticator authenticator,
            ApiDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            LongSupplier unavailablePartitions
    ) throws IOException {
        return start(address, maxConcurrentRequests, authenticator, dispatcher, errors, log, shutdownGrace,
                unavailablePartitions, Optional.empty(), (status, time) -> { });
    }

    /**
     * Starts a server that also answers the metrics endpoint, if one is
     * given, and tells of the status and the time of every request
     * below /api/v1.
     */
    public static BrokerServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            BrokerAuthenticator authenticator,
            ApiDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            LongSupplier unavailablePartitions,
            Optional<MetricsEndpoint> metrics,
            BiConsumer<Integer, Duration> apiRequests
    ) throws IOException {

        Objects.requireNonNull(address, "Address is required");
        Objects.requireNonNull(metrics, "Metrics endpoint is required, empty when absent");
        Objects.requireNonNull(apiRequests, "Request listener is required");
        Objects.requireNonNull(authenticator, "Authenticator is required");
        Objects.requireNonNull(dispatcher, "Dispatcher is required");
        Objects.requireNonNull(errors, "Error responses are required");
        Objects.requireNonNull(log, "Log is required");
        Objects.requireNonNull(shutdownGrace, "Shutdown grace is required");
        Objects.requireNonNull(unavailablePartitions, "Unavailable partitions are required");

        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("At least one concurrent request is required");
        }

        enableNoDelay();
        limitExchangeTime();
        limitHeaderTime();

        ExecutorService executor = requestExecutor(maxConcurrentRequests + EXTRA_THREADS, QUEUE_CAPACITY);

        HttpServer server;

        try {
            server = HttpServer.create(address, BACKLOG);
        } catch (IOException exception) {
            executor.shutdownNow();
            throw exception;
        }

        BrokerServer broker = new BrokerServer(server, executor, maxConcurrentRequests,
                authenticator, dispatcher, errors, log, shutdownGrace, unavailablePartitions,
                metrics, apiRequests);

        server.createContext("/", broker::handle);
        server.setExecutor(executor);
        server.start();

        return broker;
    }

    /**
     * Turns Nagle's algorithm off for the connections of the listener,
     * unless sun.net.httpserver.nodelay was set explicitly. Without it
     * the last part of every answer on a keep-alive connection waits
     * for the delayed acknowledgement of the client.
     */
    static void enableNoDelay() {
        if (System.getProperty(NO_DELAY_PROPERTY) == null) {
            System.setProperty(NO_DELAY_PROPERTY, "true");
        }
    }

    /**
     * Lets the listener close connections whose exchange takes longer
     * than the time limit, unless sun.net.httpserver.maxRspTime was
     * set explicitly. The JDK has no limit by default, so a client that
     * stops reading would keep its thread and permit until it closes
     * the connection. Closing the connection ends the blocked write.
     */
    static void limitExchangeTime() {
        if (System.getProperty(EXCHANGE_TIMEOUT_PROPERTY) == null) {
            System.setProperty(EXCHANGE_TIMEOUT_PROPERTY, Long.toString(EXCHANGE_TIMEOUT.toSeconds()));
        }
    }

    /**
     * Lets the listener close connections whose request headers take
     * longer than the time limit, unless sun.net.httpserver.maxReqTime
     * was set explicitly. The headers are read on a thread of the pool
     * before the token is known, so without a limit a few unfinished
     * requests of any local process would stop every answer.
     */
    static void limitHeaderTime() {
        if (System.getProperty(HEADER_TIMEOUT_PROPERTY) == null) {
            System.setProperty(HEADER_TIMEOUT_PROPERTY, Long.toString(HEADER_TIMEOUT.toSeconds()));
        }
    }

    static ThreadPoolExecutor requestExecutor(int threads, int queueCapacity) {

        AtomicInteger created = new AtomicInteger();

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threads,
                threads,
                IDLE_THREAD_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                task -> {
                    Thread thread = new Thread(task, "cloudforge-broker-request-" + created.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                });

        executor.allowCoreThreadTimeOut(true);

        return executor;
    }

    /** The address the listener is bound to. */
    public InetSocketAddress address() {
        return server.getAddress();
    }

    /** Permits that are free for API requests. */
    public int availablePermits() {
        return permits.availablePermits();
    }

    @Override
    public void close() {

        server.stop((int) Math.max(0, shutdownGrace.toSeconds()));
        executor.shutdown();

        try {
            if (!executor.awaitTermination(shutdownGrace.toMillis() + 1_000, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ========================================================
    // Request handling
    // ========================================================

    void handle(HttpExchange exchange) throws IOException {

        try {
            route(exchange);
        } catch (Exception exception) {
            log.accept("Broker request failed: " + exception.getClass().getSimpleName());
            if (exchange.getResponseCode() == -1) {
                sendInternalError(exchange);
            }
        } finally {
            exchange.close();
        }
    }

    private void route(HttpExchange exchange) throws IOException {

        String method = exchange.getRequestMethod();
        URI target = exchange.getRequestURI();
        String path = target.getRawPath();

        if (target.isAbsolute() || target.getRawAuthority() != null || path == null) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        if (HEALTH_PATH.equals(path)) {
            health(exchange, method);
            return;
        }

        if (metrics.isPresent() && MetricsEndpoint.PATH.equals(path)) {
            metrics.get().handle(exchange, method, maxConcurrentRequests - permits.availablePermits());
            return;
        }

        if (!path.equals(API_PREFIX) && !path.startsWith(API_PREFIX + "/")) {
            errors.send(exchange, BrokerError.NOT_FOUND);
            return;
        }

        Optional<List<String>> segments = segments(path.substring(API_PREFIX.length()));

        if (segments.isEmpty()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return;
        }

        if (!"GET".equals(method) && !"POST".equals(method)) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", API_METHODS));
            return;
        }

        if (!permits.tryAcquire()) {
            errors.send(exchange, BrokerError.BROKER_BUSY, Map.of("Retry-After", "1"));
            return;
        }

        long started = System.nanoTime();

        try {
            Optional<Principal> principal =
                    authenticator.authenticate(exchange.getRequestHeaders().get("Authorization"));

            if (principal.isEmpty()) {
                errors.send(exchange, BrokerError.UNAUTHORIZED, Map.of("WWW-Authenticate", "Bearer"));
                return;
            }

            if (!dispatcher.dispatch(exchange, principal.get(), segments.get())) {
                errors.send(exchange, BrokerError.NOT_FOUND);
            }
        } finally {
            permits.release();
            // -1 when the request failed before an answer was sent.
            apiRequests.accept(exchange.getResponseCode(), Duration.ofNanos(System.nanoTime() - started));
        }
    }

    /**
     * The segments of the part of a path after /api/v1, or none when a
     * segment is empty, is a dot segment or has a character that is
     * not unreserved.
     */
    static Optional<List<String>> segments(String rest) {

        if (rest.isEmpty()) {
            return Optional.of(List.of());
        }

        String[] parts = rest.substring(1).split("/", -1);

        for (String part : parts) {
            if (!SEGMENT.matcher(part).matches() || ".".equals(part) || "..".equals(part)) {
                return Optional.empty();
            }
        }

        return Optional.of(List.of(parts));
    }

    private void health(HttpExchange exchange, String method) throws IOException {

        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            errors.send(exchange, BrokerError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET, HEAD"));
            return;
        }

        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");

        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            return;
        }

        long unavailable = unavailablePartitions.getAsLong();
        byte[] body = unavailable == 0 ? HEALTH_BODY
                : ("{\"status\":\"DEGRADED\",\"unavailablePartitions\":" + unavailable + "}")
                .getBytes(StandardCharsets.UTF_8);

        exchange.sendResponseHeaders(200, body.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private void sendInternalError(HttpExchange exchange) {
        try {
            errors.send(exchange, BrokerError.INTERNAL_ERROR);
        } catch (IOException | RuntimeException ignored) {
            // The client connection is already broken.
        }
    }
}
