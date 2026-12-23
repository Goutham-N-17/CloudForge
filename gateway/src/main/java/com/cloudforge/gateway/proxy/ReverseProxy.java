package com.cloudforge.gateway.proxy;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.http.AbortedExchangeException;
import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.route.RoutedRequest;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Forwards one request to one backend and streams the answer back.
 *
 * <p>Redirects are passed to the client, never followed. Hop-by-hop
 * headers are removed in both directions. The request body is read up
 * to its limit before the backend is contacted; the response body is
 * streamed. The request timeout covers the whole exchange with the
 * backend, including the response body. A failed request is not
 * retried.
 */
public final class ReverseProxy implements AutoCloseable {

    /** Request headers that the gateway sets itself or must not pass on. */
    private static final Set<String> REQUEST_EXCLUDED = Set.of(
            "host",
            "content-length",
            "expect",
            "forwarded",
            "x-forwarded-for",
            "x-forwarded-host",
            "x-request-id",
            "x-forwarded-proto"
    );

    /** Response headers that the gateway listener writes itself. */
    private static final Set<String> RESPONSE_EXCLUDED = Set.of(
            "content-length",
            "date",
            "x-request-id"
    );

    private static final int STREAM_BUFFER_BYTES = 64 * 1024;

    private final HttpClient client;
    private final ScheduledExecutorService deadlines;
    private final Duration requestTimeout;
    private final int maxRequestBodyBytes;
    private final ErrorResponses errors;
    private final Consumer<String> log;
    private final BiConsumer<ForwardOutcome, Duration> forwarded;

    public ReverseProxy(
            Duration connectTimeout,
            Duration requestTimeout,
            int maxRequestBodyBytes,
            ErrorResponses errors,
            Consumer<String> log
    ) {
        this(connectTimeout, requestTimeout, maxRequestBodyBytes, errors, log, (outcome, time) -> { });
    }

    /**
     * @param forwarded told of the outcome and the time of every
     *                  forwarded request
     */
    public ReverseProxy(
            Duration connectTimeout,
            Duration requestTimeout,
            int maxRequestBodyBytes,
            ErrorResponses errors,
            Consumer<String> log,
            BiConsumer<ForwardOutcome, Duration> forwarded
    ) {
        this.forwarded = Objects.requireNonNull(forwarded, "Forward listener is required");
        Objects.requireNonNull(connectTimeout, "Connect timeout is required");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "Request timeout is required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.log = Objects.requireNonNull(log, "Log is required");

        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Timeouts must be positive");
        }

        if (maxRequestBodyBytes < 0 || maxRequestBodyBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Request body limit is out of range");
        }

        this.maxRequestBodyBytes = maxRequestBodyBytes;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(connectTimeout)
                .build();
        this.deadlines = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "cloudforge-gateway-deadlines");
            thread.setDaemon(true);
            return thread;
        });
    }

    public ForwardOutcome forward(
            HttpExchange exchange,
            RoutedRequest request,
            Backend backend
    ) throws IOException {

        long started = System.nanoTime();
        long deadline = started + requestTimeout.toNanos();
        String requestId = RequestIds.accepted(exchange.getRequestHeaders().get(RequestIds.HEADER));

        exchange.getResponseHeaders().set(RequestIds.HEADER, requestId);

        ForwardOutcome outcome = exchange(exchange, request, backend, deadline, requestId);

        forwarded.accept(outcome, Duration.ofNanos(System.nanoTime() - started));

        if (outcome != ForwardOutcome.COMPLETED && outcome != ForwardOutcome.REQUEST_REJECTED) {
            log.accept("Backend request failed for " + request.route() + ": " + outcome
                    + ", request " + requestId);
        }

        return outcome;
    }

    @Override
    public void close() {
        deadlines.shutdownNow();
        client.close();
    }

    // ========================================================
    // Request
    // ========================================================

    private ForwardOutcome exchange(
            HttpExchange exchange,
            RoutedRequest request,
            Backend backend,
            long deadline,
            String requestId
    ) throws IOException {

        Headers incoming = exchange.getRequestHeaders();
        String method = exchange.getRequestMethod();

        OptionalLong declaredLength = contentLength(incoming.getFirst("Content-Length"));
        boolean hasBody = declaredLength.isPresent() || incoming.containsKey("Transfer-Encoding");

        if (declaredLength.isPresent() && declaredLength.getAsLong() > maxRequestBodyBytes) {
            errors.send(exchange, GatewayError.PAYLOAD_TOO_LARGE);
            return ForwardOutcome.REQUEST_REJECTED;
        }

        byte[] body = null;

        if (hasBody) {
            try (InputStream input = exchange.getRequestBody()) {
                body = input.readNBytes(maxRequestBodyBytes + 1);
            }
            if (body.length > maxRequestBodyBytes) {
                errors.send(exchange, GatewayError.PAYLOAD_TOO_LARGE);
                return ForwardOutcome.REQUEST_REJECTED;
            }
        }

        long remaining = deadline - System.nanoTime();

        if (remaining <= 0) {
            errors.send(exchange, GatewayError.GATEWAY_TIMEOUT);
            return ForwardOutcome.BACKEND_TIMEOUT;
        }

        HttpRequest upstream;

        try {
            upstream = upstreamRequest(exchange, request, backend, method, body, remaining, requestId);
        } catch (IllegalArgumentException exception) {
            errors.send(exchange, GatewayError.INVALID_REQUEST);
            return ForwardOutcome.REQUEST_REJECTED;
        }

        HttpResponse<InputStream> response;

        try {
            response = client.send(upstream, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException exception) {
            errors.send(exchange, GatewayError.GATEWAY_TIMEOUT);
            return ForwardOutcome.BACKEND_TIMEOUT;
        } catch (ConnectException exception) {
            errors.send(exchange, GatewayError.BAD_GATEWAY);
            return ForwardOutcome.BACKEND_UNAVAILABLE;
        } catch (IOException exception) {
            errors.send(exchange, GatewayError.BAD_GATEWAY);
            return ForwardOutcome.BAD_RESPONSE;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            errors.send(exchange, GatewayError.BAD_GATEWAY);
            return ForwardOutcome.ABORTED;
        }

        return respond(exchange, request, method, response, deadline, requestId);
    }

    private static HttpRequest upstreamRequest(
            HttpExchange exchange,
            RoutedRequest request,
            Backend backend,
            String method,
            byte[] body,
            long remainingNanos,
            String requestId
    ) {
        Headers incoming = exchange.getRequestHeaders();

        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://" + backend.authority() + request.upstreamTarget()))
                .timeout(Duration.ofNanos(remainingNanos));

        if (body != null) {
            builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            // Without a body these methods send no Content-Length.
            switch (method) {
                case "GET" -> builder.GET();
                case "HEAD" -> builder.HEAD();
                case "DELETE" -> builder.DELETE();
                default -> builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
        }

        Set<String> excluded = HopByHopHeaders.excluded(incoming.get("Connection"), REQUEST_EXCLUDED);

        for (Map.Entry<String, List<String>> header : incoming.entrySet()) {
            String name = header.getKey();
            if (name == null || HopByHopHeaders.isExcluded(name, excluded)) {
                continue;
            }
            for (String value : header.getValue()) {
                builder.header(name, value);
            }
        }

        builder.header("X-Forwarded-For", exchange.getRemoteAddress().getAddress().getHostAddress());
        builder.header("X-Forwarded-Proto", "http");
        builder.header(RequestIds.HEADER, requestId);

        String host = incoming.getFirst("Host");
        if (host != null && !host.isBlank()) {
            builder.header("X-Forwarded-Host", host);
        }

        return builder.build();
    }

    // ========================================================
    // Response
    // ========================================================

    private ForwardOutcome respond(
            HttpExchange exchange,
            RoutedRequest request,
            String method,
            HttpResponse<InputStream> response,
            long deadline,
            String requestId
    ) throws IOException {

        InputStream body = response.body();
        AtomicBoolean expired = new AtomicBoolean();

        // The client timeout ends with the response headers; a stalled
        // body is ended by closing its stream at the deadline.
        ScheduledFuture<?> timer = deadlines.schedule(() -> {
            expired.set(true);
            closeQuietly(body);
        }, Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);

        try (body) {

            long length;

            try {
                length = copyHeaders(exchange, method, response);
            } catch (IllegalArgumentException exception) {
                timer.cancel(false);
                exchange.getResponseHeaders().clear();
                exchange.getResponseHeaders().set(RequestIds.HEADER, requestId);
                errors.send(exchange, GatewayError.BAD_GATEWAY);
                return ForwardOutcome.BAD_RESPONSE;
            }

            exchange.sendResponseHeaders(response.statusCode(), length);

            if (length != -1) {
                // Not closed on failure: closing would complete a chunked answer.
                OutputStream output = exchange.getResponseBody();
                stream(body, output);
                if (expired.get()) {
                    throw new IOException("The response deadline passed");
                }
                output.close();
            }

            timer.cancel(false);
            return ForwardOutcome.COMPLETED;

        } catch (IOException exception) {

            timer.cancel(false);
            ForwardOutcome outcome = expired.get() ? ForwardOutcome.BACKEND_TIMEOUT : ForwardOutcome.ABORTED;

            if (exchange.getResponseCode() == -1) {
                exchange.getResponseHeaders().clear();
                exchange.getResponseHeaders().set(RequestIds.HEADER, requestId);
                errors.send(exchange, expired.get() ? GatewayError.GATEWAY_TIMEOUT : GatewayError.BAD_GATEWAY);
                return outcome;
            }

            log.accept("Backend request failed for " + request.route() + ": " + outcome
                    + ", request " + requestId);
            throw new AbortedExchangeException();
        }
    }

    /**
     * Copies the end-to-end headers of the backend and returns the
     * length argument of {@link HttpExchange#sendResponseHeaders}.
     */
    private static long copyHeaders(HttpExchange exchange, String method, HttpResponse<?> response) {

        HttpHeaders upstream = response.headers();
        Headers outgoing = exchange.getResponseHeaders();
        Set<String> excluded = HopByHopHeaders.excluded(
                upstream.allValues("Connection"), RESPONSE_EXCLUDED);

        upstream.map().forEach((name, values) -> {
            if (!name.startsWith(":") && !HopByHopHeaders.isExcluded(name, excluded)) {
                values.forEach(value -> outgoing.add(name, value));
            }
        });

        int status = response.statusCode();
        OptionalLong length = contentLength(upstream.firstValue("Content-Length").orElse(null));

        // HEAD answers and 304 carry the length of a body they do not send.
        if ("HEAD".equals(method) || status == 304) {
            length.ifPresent(value -> outgoing.set("Content-Length", Long.toString(value)));
            return -1;
        }

        if (status < 200 || status == 204) {
            return -1;
        }

        if (length.isPresent()) {
            return length.getAsLong() == 0 ? -1 : length.getAsLong();
        }

        // Unknown length: the listener sends the body chunked.
        return 0;
    }

    /**
     * Copies the body and flushes after every read, so a slowly
     * produced answer reaches the client as it arrives.
     */
    private static void stream(InputStream input, OutputStream output) throws IOException {

        byte[] buffer = new byte[STREAM_BUFFER_BYTES];
        int read;

        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
            output.flush();
        }
    }

    static OptionalLong contentLength(String value) {

        if (value == null || value.isEmpty() || value.length() > 18) {
            return OptionalLong.empty();
        }

        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') {
                return OptionalLong.empty();
            }
        }

        return OptionalLong.of(Long.parseLong(value));
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // The stream is abandoned either way.
        }
    }
}
