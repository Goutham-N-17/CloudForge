package com.cloudforge.gateway.http;

import com.cloudforge.gateway.route.RouteParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The HTTP listener of the gateway.
 *
 * <p>Requests run on a bounded pool of platform threads. The listener
 * of the JDK writes responses inside synchronized methods, so a
 * virtual thread that waits for a slow client would hold its carrier
 * thread and could stop every other request.
 *
 * <p>Routed requests need one of a fixed number of permits; without a
 * free permit the gateway answers 503 at once instead of queueing work
 * without bound. The pool has more threads than permits, so health
 * checks and rejections are answered while every permit is in use.
 * When the pool and its queue are full, the listener closes new
 * connections.
 *
 * <p>The listener of the JDK writes the headers and the body of an
 * answer separately and leaves Nagle's algorithm on unless
 * sun.net.httpserver.nodelay is set. On a keep-alive connection
 * the last part of every answer then waits for the delayed
 * acknowledgement of the client, about 40 ms on Linux. The gateway
 * therefore enables TCP_NODELAY before it creates its listener,
 * unless the property was set explicitly.
 */
public final class GatewayServer implements AutoCloseable {

    public static final String HEALTH_PATH = "/gateway/health";

    static final Set<String> METHODS = Set.of(
            "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"
    );

    static final String ALLOWED_METHODS = "GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS";

    /** Read once by the JDK, when the first listener of the process is created. */
    static final String NO_DELAY_PROPERTY = "sun.net.httpserver.nodelay";

    private static final int BACKLOG = 128;

    /** Threads beyond the permits, for health checks and quick answers. */
    static final int EXTRA_THREADS = 16;

    static final int QUEUE_CAPACITY = 256;

    private static final long IDLE_THREAD_SECONDS = 30;

    private static final byte[] HEALTH_BODY =
            "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;
    private final ExecutorService executor;
    private final Semaphore permits;
    private final RouteDispatcher dispatcher;
    private final ErrorResponses errors;
    private final Consumer<String> log;
    private final Duration shutdownGrace;
    private final int maxConcurrentRequests;
    private final Optional<MetricsEndpoint> metrics;

    private GatewayServer(
            HttpServer server,
            ExecutorService executor,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            Optional<MetricsEndpoint> metrics
    ) {
        this.server = server;
        this.executor = executor;
        this.maxConcurrentRequests = maxConcurrentRequests;
        this.metrics = metrics;
        this.permits = new Semaphore(maxConcurrentRequests);
        this.dispatcher = dispatcher;
        this.errors = errors;
        this.log = log;
        this.shutdownGrace = shutdownGrace;
    }

    /**
     * Turns Nagle's algorithm off for the connections of the listener,
     * unless sun.net.httpserver.nodelay was set explicitly.
     */
    static void enableNoDelay() {
        if (System.getProperty(NO_DELAY_PROPERTY) == null) {
            System.setProperty(NO_DELAY_PROPERTY, "true");
        }
    }

    public static GatewayServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace
    ) throws IOException {
        return start(address, maxConcurrentRequests, dispatcher, errors, log, shutdownGrace, Optional.empty());
    }

    /**
     * Starts a listener that also answers the metrics endpoint, if one
     * is given.
     */
    public static GatewayServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            Optional<MetricsEndpoint> metrics
    ) throws IOException {

        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("At least one concurrent request is required");
        }

        return start(address, maxConcurrentRequests, dispatcher, errors, log, shutdownGrace,
                requestExecutor(maxConcurrentRequests + EXTRA_THREADS, QUEUE_CAPACITY), metrics);
    }

    static GatewayServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            ExecutorService executor
    ) throws IOException {
        return start(address, maxConcurrentRequests, dispatcher, errors, log, shutdownGrace, executor,
                Optional.empty());
    }

    static GatewayServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace,
            ExecutorService executor,
            Optional<MetricsEndpoint> metrics
    ) throws IOException {

        Objects.requireNonNull(address, "Address is required");
        Objects.requireNonNull(metrics, "Metrics endpoint is required, empty when absent");
        Objects.requireNonNull(dispatcher, "Dispatcher is required");
        Objects.requireNonNull(errors, "Error responses are required");
        Objects.requireNonNull(log, "Log is required");
        Objects.requireNonNull(shutdownGrace, "Shutdown grace is required");

        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("At least one concurrent request is required");
        }

        Objects.requireNonNull(executor, "Executor is required");

        enableNoDelay();

        HttpServer server;

        try {
            server = HttpServer.create(address, BACKLOG);
        } catch (IOException exception) {
            executor.shutdownNow();
            throw exception;
        }

        GatewayServer gateway = new GatewayServer(
                server, executor, maxConcurrentRequests, dispatcher, errors, log, shutdownGrace, metrics);

        server.createContext("/", gateway::handle);
        server.setExecutor(executor);
        server.start();

        return gateway;
    }

    /**
     * A pool of platform threads that ends idle threads. Tasks beyond
     * the threads wait in a bounded queue; beyond the queue they are
     * rejected, and the listener then closes the connection.
     */
    static ThreadPoolExecutor requestExecutor(int threads, int queueCapacity) {

        AtomicInteger created = new AtomicInteger();

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threads,
                threads,
                IDLE_THREAD_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                task -> {
                    Thread thread = new Thread(task, "cloudforge-gateway-request-" + created.incrementAndGet());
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

    /** Permits that are free for routed requests. */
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
        } catch (AbortedExchangeException aborted) {
            // Not closed: closing would end a chunked answer as if it
            // were complete. The listener closes the connection instead.
            throw aborted;
        } catch (Exception exception) {
            log.accept("Gateway request failed: " + exception.getClass().getSimpleName());
            if (exchange.getResponseCode() != -1) {
                throw new AbortedExchangeException();
            }
            sendInternalError(exchange);
        }

        exchange.close();
    }

    private void route(HttpExchange exchange) throws IOException {

        String method = exchange.getRequestMethod();
        URI target = exchange.getRequestURI();

        if (!target.isAbsolute()
                && target.getRawAuthority() == null
                && HEALTH_PATH.equals(target.getRawPath())) {
            health(exchange, method);
            return;
        }

        if (metrics.isPresent()
                && !target.isAbsolute()
                && target.getRawAuthority() == null
                && MetricsEndpoint.PATH.equals(target.getRawPath())) {
            metrics.get().handle(exchange, method, maxConcurrentRequests - permits.availablePermits());
            return;
        }

        if (!METHODS.contains(method)) {
            errors.send(exchange, GatewayError.METHOD_NOT_ALLOWED,
                    Map.of("Allow", ALLOWED_METHODS));
            return;
        }

        switch (RouteParser.parse(target)) {
            case RouteParser.Invalid invalid -> errors.send(exchange, GatewayError.INVALID_REQUEST);
            case RouteParser.NotRouted notRouted -> errors.send(exchange, GatewayError.ROUTE_NOT_FOUND);
            case RouteParser.Routed routed -> dispatch(exchange, routed);
        }
    }

    private void dispatch(HttpExchange exchange, RouteParser.Routed routed) throws IOException {

        if (!permits.tryAcquire()) {
            errors.send(exchange, GatewayError.GATEWAY_BUSY, Map.of("Retry-After", "1"));
            return;
        }

        try {
            if (!dispatcher.dispatch(exchange, routed.request())) {
                errors.send(exchange, GatewayError.ROUTE_NOT_FOUND);
            }
        } finally {
            permits.release();
        }
    }

    private void health(HttpExchange exchange, String method) throws IOException {

        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            errors.send(exchange, GatewayError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET, HEAD"));
            return;
        }

        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");

        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            return;
        }

        exchange.sendResponseHeaders(200, HEALTH_BODY.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(HEALTH_BODY);
        }
    }

    private void sendInternalError(HttpExchange exchange) {

        try {
            errors.send(exchange, GatewayError.INTERNAL_ERROR);
        } catch (IOException | RuntimeException ignored) {
            // The client connection is already broken.
        }
    }
}
