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
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The HTTP listener of the gateway.
 *
 * <p>Every request runs on its own virtual thread. Routed requests
 * need one of a fixed number of permits; without a free permit the
 * gateway answers 503 at once instead of queueing work without bound.
 */
public final class GatewayServer implements AutoCloseable {

    public static final String HEALTH_PATH = "/gateway/health";

    static final Set<String> METHODS = Set.of(
            "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"
    );

    static final String ALLOWED_METHODS = "GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS";

    private static final int BACKLOG = 128;

    private static final byte[] HEALTH_BODY =
            "{\"status\":\"UP\"}".getBytes(StandardCharsets.UTF_8);

    private final HttpServer server;
    private final ExecutorService executor;
    private final Semaphore permits;
    private final RouteDispatcher dispatcher;
    private final ErrorResponses errors;
    private final Consumer<String> log;
    private final Duration shutdownGrace;

    private GatewayServer(
            HttpServer server,
            ExecutorService executor,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace
    ) {
        this.server = server;
        this.executor = executor;
        this.permits = new Semaphore(maxConcurrentRequests);
        this.dispatcher = dispatcher;
        this.errors = errors;
        this.log = log;
        this.shutdownGrace = shutdownGrace;
    }

    public static GatewayServer start(
            InetSocketAddress address,
            int maxConcurrentRequests,
            RouteDispatcher dispatcher,
            ErrorResponses errors,
            Consumer<String> log,
            Duration shutdownGrace
    ) throws IOException {

        Objects.requireNonNull(address, "Address is required");
        Objects.requireNonNull(dispatcher, "Dispatcher is required");
        Objects.requireNonNull(errors, "Error responses are required");
        Objects.requireNonNull(log, "Log is required");
        Objects.requireNonNull(shutdownGrace, "Shutdown grace is required");

        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("At least one concurrent request is required");
        }

        HttpServer server = HttpServer.create(address, BACKLOG);
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

        GatewayServer gateway = new GatewayServer(
                server, executor, maxConcurrentRequests, dispatcher, errors, log, shutdownGrace);

        server.createContext("/", gateway::handle);
        server.setExecutor(executor);
        server.start();

        return gateway;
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

    void handle(HttpExchange exchange) {

        try {
            route(exchange);
        } catch (Exception exception) {
            log.accept("Gateway request failed: " + exception.getClass().getSimpleName());
            sendInternalError(exchange);
        } finally {
            exchange.close();
        }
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

        // Once the status line is sent, only closing the exchange is left.
        if (exchange.getResponseCode() != -1) {
            return;
        }

        try {
            errors.send(exchange, GatewayError.INTERNAL_ERROR);
        } catch (IOException | RuntimeException ignored) {
            // The client connection is already broken.
        }
    }
}
