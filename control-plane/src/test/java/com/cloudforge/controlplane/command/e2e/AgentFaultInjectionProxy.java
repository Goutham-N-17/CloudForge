
package com.cloudforge.controlplane.command.e2e;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Test-only HTTP proxy for deterministic Agent
 * communication fault injection.
 *
 * Supports intercepting the first command result:
 *
 * 1. Before forwarding the request upstream.
 * 2. After receiving a successful upstream response.
 *
 * All subsequent requests are forwarded normally.
 *
 * This component is restricted to isolated
 * end-to-end test infrastructure.
 */
final class AgentFaultInjectionProxy implements AutoCloseable {

    // ========================================================
    // A. Configuration
    // ========================================================

    enum FaultMode {

        HOLD_BEFORE_FORWARDING,

        HOLD_AFTER_UPSTREAM_SUCCESS
    }

    private static final int MAX_BODY_BYTES = 1024 * 1024;

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(15);

    private static final Duration HOLD_TIMEOUT =
            Duration.ofSeconds(20);

    private static final Set<String> EXCLUDED_HEADERS = Set.of(
            "connection",
            "content-length",
            "expect",
            "host",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "proxy-connection",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "http2-settings"
    );

    // ========================================================
    // B. Runtime state
    // ========================================================

    private final URI upstream;

    private final FaultMode faultMode;

    private final HttpServer server;

    private final HttpClient client;

    private final ExecutorService workers;

    private final AtomicBoolean interceptNextResult =
            new AtomicBoolean(true);

    private final AtomicBoolean closed =
            new AtomicBoolean(false);

    private final CountDownLatch resultHeld =
            new CountDownLatch(1);

    private final CountDownLatch releaseHeldResult =
            new CountDownLatch(1);

    // ========================================================
    // C. Construction
    // ========================================================

    /**
     * Preserves the original fault injection behavior.
     */
    AgentFaultInjectionProxy(URI upstream)
            throws IOException {

        this(
                upstream,
                FaultMode.HOLD_BEFORE_FORWARDING
        );
    }

    /**
     * Creates a proxy with an explicitly selected fault mode.
     */
    AgentFaultInjectionProxy(
            URI upstream,
            FaultMode faultMode
    ) throws IOException {

        this.faultMode = Objects.requireNonNull(
                faultMode,
                "Fault mode is required"
        );

        this.upstream = Objects.requireNonNull(
                upstream,
                "Upstream URI is required"
        );

        if (!"http".equals(upstream.getScheme())
                || !"127.0.0.1".equals(upstream.getHost())
                || upstream.getPort() <= 0
                || upstream.getRawUserInfo() != null
                || !upstream.getRawPath().isEmpty()
                || upstream.getRawQuery() != null
                || upstream.getRawFragment() != null) {

            throw new IllegalArgumentException(
                    "Proxy requires a loopback HTTP origin"
            );
        }

        client = HttpClient.newBuilder()

                .version(HttpClient.Version.HTTP_1_1)

                .connectTimeout(Duration.ofSeconds(5))

                .followRedirects(HttpClient.Redirect.NEVER)

                .build();

        workers = Executors.newFixedThreadPool(4);

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.setExecutor(workers);

        server.createContext(
                "/",
                this::handle
        );

        server.start();
    }

    // ========================================================
    // D. Proxy endpoint
    // ========================================================

    URI endpoint() {

        return URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );
    }

    // ========================================================
    // E. Deterministic fault synchronization
    // ========================================================

    void awaitResultHeld(Duration timeout)
            throws InterruptedException {

        Objects.requireNonNull(timeout);

        if (timeout.isNegative() || timeout.isZero()) {

            throw new IllegalArgumentException(
                    "Timeout must be positive"
            );
        }

        if (!resultHeld.await(
                timeout.toNanos(),
                TimeUnit.NANOSECONDS)) {

            throw new AssertionError(
                    "Agent result request was not intercepted"
            );
        }
    }

    /**
     * Releases the held exchange without forwarding the
     * intercepted request or response to its destination.
     */
    void dropHeldResult() {

        releaseHeldResult.countDown();
    }

    /**
     * Signals that the selected fault point has been reached
     * and waits for the test thread to release the exchange.
     */
    private void holdAndDropResult()
            throws InterruptedException {

        resultHeld.countDown();

        releaseHeldResult.await(
                HOLD_TIMEOUT.toMillis(),
                TimeUnit.MILLISECONDS
        );
    }

    // ========================================================
    // F. Incoming request processing
    // ========================================================

    private void handle(HttpExchange exchange)
            throws IOException {

        try {

            byte[] body;

            try (InputStream input =
                         exchange.getRequestBody()) {

                body = readBoundedBody(input);
            }

            boolean interceptResult =
                    isResultRequest(exchange)

                    && interceptNextResult.compareAndSet(
                            true,
                            false
                    );

            // ------------------------------------------------
            // Fault mode 1:
            //
            // Prevent the result request from reaching
            // the Control Plane.
            // ------------------------------------------------

            if (interceptResult

                    && faultMode
                    == FaultMode.HOLD_BEFORE_FORWARDING) {

                holdAndDropResult();

                return;
            }

            // ------------------------------------------------
            // Fault mode 2:
            //
            // Forward the result request but intercept
            // its successful upstream response before
            // delivering it to the Agent.
            // ------------------------------------------------

            boolean interceptSuccessfulResponse =
                    interceptResult

                    && faultMode
                    == FaultMode.HOLD_AFTER_UPSTREAM_SUCCESS;

            forward(
                    exchange,
                    body,
                    interceptSuccessfulResponse
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

        } finally {

            exchange.close();
        }
    }

    private static boolean isResultRequest(
            HttpExchange exchange
    ) {

        return exchange.getRequestURI()
                .getPath()
                .endsWith("/result");
    }

    // ========================================================
    // G. Normal request forwarding
    // ========================================================

    private void forward(
            HttpExchange exchange,
            byte[] body,
            boolean interceptSuccessfulResponse
    ) throws IOException, InterruptedException {

        String relativeUri =
                exchange.getRequestURI()
                        .toASCIIString();

        if (!relativeUri.startsWith("/")
                || relativeUri.startsWith("//")) {

            throw new IOException(
                    "Unsupported proxy request URI"
            );
        }

        URI target = URI.create(
                upstream.toASCIIString()
                        + relativeUri
        );

        HttpRequest.Builder request =
                HttpRequest.newBuilder()

                        .uri(target)

                        .timeout(REQUEST_TIMEOUT);

        // Forward permitted request headers.

        exchange.getRequestHeaders().forEach(
                (name, values) -> {

                    if (canForwardHeader(name)) {

                        values.forEach(
                                value -> request.header(
                                        name,
                                        value
                                )
                        );
                    }
                }
        );

        // Preserve the original HTTP method and body.

        request.method(
                exchange.getRequestMethod(),

                body.length == 0

                        ? HttpRequest.BodyPublishers.noBody()

                        : HttpRequest.BodyPublishers
                                .ofByteArray(body)
        );

        // Execute the real upstream HTTP request.

        HttpResponse<InputStream> response =
                client.send(

                        request.build(),

                        HttpResponse.BodyHandlers.ofInputStream()
                );

        byte[] responseBody;

        try (InputStream input = response.body()) {

            responseBody = readBoundedBody(input);
        }

        // ----------------------------------------------------
        // Intercept a successful upstream result response.
        //
        // The Control Plane has returned a complete successful
        // response, but the Agent must not receive it.
        //
        // Database durability is independently verified by
        // the corresponding end-to-end test.
        // ----------------------------------------------------

        if (interceptSuccessfulResponse

                && response.statusCode() >= 200

                && response.statusCode() < 300) {

            holdAndDropResult();

            return;
        }

        // Forward permitted response headers.

        response.headers().map().forEach(
                (name, values) -> {

                    if (canForwardHeader(name)) {

                        values.forEach(
                                value -> exchange
                                        .getResponseHeaders()
                                        .add(name, value)
                        );
                    }
                }
        );

        // Determine whether the HTTP response permits a body.

        boolean bodyAllowed =

                !"HEAD".equalsIgnoreCase(
                        exchange.getRequestMethod()
                )

                && response.statusCode() != 204

                && response.statusCode() != 304

                && responseBody.length > 0;

        exchange.sendResponseHeaders(
                response.statusCode(),

                bodyAllowed
                        ? responseBody.length
                        : -1
        );

        if (bodyAllowed) {

            exchange.getResponseBody()
                    .write(responseBody);
        }
    }

    private static boolean canForwardHeader(String name) {

        return !EXCLUDED_HEADERS.contains(
                name.toLowerCase(Locale.ROOT)
        );
    }

    // ========================================================
    // H. Bounded body processing
    // ========================================================

    private static byte[] readBoundedBody(
            InputStream input
    ) throws IOException {

        byte[] body = input.readNBytes(
                MAX_BODY_BYTES + 1
        );

        if (body.length > MAX_BODY_BYTES) {

            throw new IOException(
                    "Proxy message exceeds test body limit"
            );
        }

        return body;
    }

    // ========================================================
    // I. Cleanup
    // ========================================================

    @Override
    public void close()
            throws InterruptedException {

        if (!closed.compareAndSet(
                false,
                true)) {

            return;
        }

        // Release any request currently held by the proxy.

        dropHeldResult();

        // Stop accepting incoming connections.

        server.stop(0);

        // Interrupt active proxy workers.

        workers.shutdownNow();

        // Shut down the upstream HTTP client.

        client.shutdownNow();

        // Verify that proxy worker threads terminate.

        if (!workers.awaitTermination(
                10,
                TimeUnit.SECONDS)) {

            throw new AssertionError(
                    "Proxy workers did not terminate"
            );
        }
    }
}
