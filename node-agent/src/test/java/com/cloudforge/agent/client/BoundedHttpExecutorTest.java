package com.cloudforge.agent.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import java.nio.charset.StandardCharsets;

import java.time.Duration;

import java.util.Arrays;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class BoundedHttpExecutorTest {

    private static final int DEFAULT_LIMIT = 16384;

    private static final Duration DEFAULT_TIMEOUT =
            Duration.ofSeconds(3);

    private HttpServer server;

    private HttpClient httpClient;

    private BoundedHttpExecutor executor;

    private ExecutorService serverWorkers;

    private CountDownLatch releaseServer;

    private AtomicInteger receivedRequests;

    // ==========================================
    // Test environment lifecycle
    // ==========================================

    @BeforeEach
    void setUp() throws IOException {

        releaseServer = new CountDownLatch(1);

        receivedRequests = new AtomicInteger();

        serverWorkers =
                Executors.newCachedThreadPool();

        server = HttpServer.create(

                new InetSocketAddress(
                        "127.0.0.1",
                        0
                ),

                0
        );

        server.setExecutor(serverWorkers);

        server.start();

        httpClient = HttpClient.newBuilder()

                .connectTimeout(
                        Duration.ofSeconds(2)
                )

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .proxy(
                        HttpClient.Builder.NO_PROXY
                )

                .version(
                        HttpClient.Version.HTTP_1_1
                )

                .build();

        executor =
                new BoundedHttpExecutor(httpClient);
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        // Release intentionally stalled handlers
        // before shutting down the HTTP client.

        if (releaseServer != null) {

            releaseServer.countDown();
        }

        try {

            if (server != null) {

                server.stop(0);
            }

        } finally {

            try {

                if (httpClient != null) {

                    httpClient.shutdownNow();

                    assertTrue(
                            httpClient.awaitTermination(
                                    Duration.ofSeconds(5)
                            )
                    );
                }

            } finally {

                if (serverWorkers != null) {

                    serverWorkers.shutdownNow();

                    assertTrue(
                            serverWorkers.awaitTermination(
                                    5,
                                    TimeUnit.SECONDS
                            )
                    );
                }
            }
        }
    }

    // ==========================================
    // Reusable helpers
    // ==========================================

    private HttpRequest request(String path) {

        String url =
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
                        + path;

        return HttpRequest.newBuilder()

                .uri(URI.create(url))

                .GET()

                .build();
    }

    private static byte[] utf8(String value) {

        return value.getBytes(
                StandardCharsets.UTF_8
        );
    }

    private static byte[] payload(int size) {

        byte[] result = new byte[size];

        Arrays.fill(result, (byte) 65);

        return result;
    }

    private void configureResponse(
            String path,
            int status,
            byte[] body,
            boolean chunked
    ) {

        server.createContext(
                path,
                exchange -> {

                    receivedRequests.incrementAndGet();

                    respond(
                            exchange,
                            status,
                            body,
                            chunked
                    );
                }
        );
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            byte[] body,
            boolean chunked
    ) throws IOException {

        try {

            exchange.getResponseHeaders()
                    .set(
                            "Content-Type",
                            "application/json"
                    );

            long responseLength;

            if (body.length == 0) {

                responseLength = -1;

            } else if (chunked) {

                responseLength = 0;

            } else {

                responseLength = body.length;
            }

            exchange.sendResponseHeaders(
                    status,
                    responseLength
            );

            if (body.length > 0) {

                exchange.getResponseBody()
                        .write(body);
            }

        } finally {

            exchange.close();
        }
    }

    private void awaitServerRelease() {

        try {

            releaseServer.await(
                    10,
                    TimeUnit.SECONDS
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();
        }
    }

    private static void assertSanitized(
            Throwable exception
    ) {

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );
    }

    // ==========================================
    // Constructor and argument validation
    // ==========================================

    @Test
    void shouldRejectNullHttpClient() {

        assertThrows(
                NullPointerException.class,

                () -> new BoundedHttpExecutor(null)
        );
    }

    @Test
    void shouldRejectNullHttpRequest() {

        assertThrows(
                NullPointerException.class,

                () -> executor.execute(
                        null,
                        DEFAULT_TIMEOUT,
                        DEFAULT_LIMIT
                )
        );

        assertEquals(
                0,
                receivedRequests.get()
        );
    }

    @Test
    void shouldRejectNullTimeout() {

        assertThrows(
                NullPointerException.class,

                () -> executor.execute(
                        request("/"),
                        null,
                        DEFAULT_LIMIT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0,
            -1,
            -1000,
            Long.MIN_VALUE
    })
    void shouldRejectNonPositiveTimeout(
            long milliseconds
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> executor.execute(

                                request("/"),

                                Duration.ofMillis(
                                        milliseconds
                                ),

                                DEFAULT_LIMIT
                        )
                );

        assertEquals(
                "HTTP execution timeout must be positive",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectTimeoutThatOverflowsNanoseconds() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> executor.execute(

                                request("/"),

                                Duration.ofSeconds(
                                        Long.MAX_VALUE
                                ),

                                DEFAULT_LIMIT
                        )
                );

        assertEquals(
                "HTTP execution timeout is too large",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            -1,
            -100,
            Integer.MIN_VALUE
    })
    void shouldRejectInvalidMaximumResponseSize(
            int limit
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> executor.execute(

                                request("/"),

                                DEFAULT_TIMEOUT,

                                limit
                        )
                );

        assertEquals(
                "Maximum response size must be positive",
                exception.getMessage()
        );
    }

    // ==========================================
    // Successful HTTP execution
    // ==========================================

    @Test
    void shouldReturnSuccessfulResponse()
            throws Exception {

        byte[] expected =
                utf8("{\"status\":\"UP\"}");

        configureResponse(
                "/health",
                200,
                expected,
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/health"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertEquals(
                200,
                response.statusCode()
        );

        assertArrayEquals(
                expected,
                response.body()
        );

        assertEquals(

                "application/json",

                response.headers()
                        .firstValue("Content-Type")
                        .orElseThrow()
        );

        assertEquals(
                1,
                receivedRequests.get()
        );
    }

    @Test
    void shouldReturnEmptyResponse()
            throws Exception {

        configureResponse(
                "/empty",
                204,
                new byte[0],
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/empty"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertEquals(
                204,
                response.statusCode()
        );

        assertArrayEquals(
                new byte[0],
                response.body()
        );
    }

    @Test
    void shouldPreserveBinaryResponse()
            throws Exception {

        byte[] expected = {
                0,
                1,
                127,
                (byte) 128,
                (byte) 255
        };

        configureResponse(
                "/binary",
                200,
                expected,
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/binary"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertArrayEquals(
                expected,
                response.body()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            201,
            400,
            401,
            409,
            500,
            503
    })
    void shouldPreserveHttpStatusCode(
            int status
    ) throws Exception {

        configureResponse(
                "/status",
                status,
                utf8("{}"),
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/status"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertEquals(
                status,
                response.statusCode()
        );
    }

    // ==========================================
    // Fixed-length response size limits
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            4096,
            8192,
            16383,
            16384
    })
    void shouldAcceptFixedLengthResponseWithinLimit(
            int size
    ) throws Exception {

        byte[] expected = payload(size);

        configureResponse(
                "/fixed",
                200,
                expected,
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/fixed"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertArrayEquals(
                expected,
                response.body()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768,
            65536
    })
    void shouldRejectOversizedFixedLengthResponse(
            int size
    ) {

        configureResponse(
                "/oversized",
                200,
                payload(size),
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> executor.execute(

                                request("/oversized"),

                                DEFAULT_TIMEOUT,

                                DEFAULT_LIMIT
                        )
                );

        assertFalse(
                exception instanceof HttpTimeoutException
        );

        assertEquals(
                "HTTP response could not be completed",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Chunked response size limits
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            4096,
            16383,
            16384
    })
    void shouldAcceptChunkedResponseWithinLimit(
            int size
    ) throws Exception {

        byte[] expected = payload(size);

        configureResponse(
                "/chunked",
                200,
                expected,
                true
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/chunked"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertArrayEquals(
                expected,
                response.body()
        );

        assertTrue(
                response.headers()
                        .firstValue("Content-Length")
                        .isEmpty()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768,
            65536
    })
    void shouldRejectOversizedChunkedResponse(
            int size
    ) {

        configureResponse(
                "/oversized-chunked",
                200,
                payload(size),
                true
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> executor.execute(

                                request("/oversized-chunked"),

                                DEFAULT_TIMEOUT,

                                DEFAULT_LIMIT
                        )
                );

        assertFalse(
                exception instanceof HttpTimeoutException
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Custom maximum byte limit
    // ==========================================

    @Test
    void shouldEnforceCallerSpecificMaximumSize() {

        configureResponse(
                "/custom-limit",
                200,
                payload(9),
                false
        );

        assertThrows(
                IOException.class,

                () -> executor.execute(

                        request("/custom-limit"),

                        DEFAULT_TIMEOUT,

                        8
                )
        );
    }

    @Test
    void shouldAcceptExactCallerSpecificMaximumSize()
            throws Exception {

        configureResponse(
                "/custom-limit",
                200,
                payload(8),
                false
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/custom-limit"),

                        DEFAULT_TIMEOUT,

                        8
                );

        assertArrayEquals(
                payload(8),
                response.body()
        );
    }

    // ==========================================
    // Delayed response headers
    // ==========================================

    @Test
    void shouldEnforceDeadlineWhenHeadersAreDelayed() {

        server.createContext(
                "/delayed-headers",
                exchange -> {

                    receivedRequests.incrementAndGet();

                    try {

                        awaitServerRelease();

                    } finally {

                        exchange.close();
                    }
                }
        );

        long startedAt = System.nanoTime();

        HttpTimeoutException exception =
                assertThrows(
                        HttpTimeoutException.class,

                        () -> executor.execute(

                                request("/delayed-headers"),

                                Duration.ofMillis(1000),

                                DEFAULT_LIMIT
                        )
                );

        long elapsedMillis =
                TimeUnit.NANOSECONDS.toMillis(
                        System.nanoTime() - startedAt
                );

        assertEquals(
                "HTTP execution deadline exceeded",
                exception.getMessage()
        );

        assertTrue(
                elapsedMillis < 5000,
                "Deadline was not enforced promptly"
        );

        assertEquals(
                1,
                receivedRequests.get()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Stalled response body
    // ==========================================

    @Test
    void shouldEnforceDeadlineAfterHeadersAndPartialBody() {

        CountDownLatch partialBodySent =
                new CountDownLatch(1);

        server.createContext(
                "/stalled-body",
                exchange -> {

                    receivedRequests.incrementAndGet();

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                100
                        );

                        exchange.getResponseBody()
                                .write(
                                        utf8("partial")
                                );

                        exchange.getResponseBody()
                                .flush();

                        partialBodySent.countDown();

                        awaitServerRelease();

                    } finally {

                        exchange.close();
                    }
                }
        );

        long startedAt = System.nanoTime();

        HttpTimeoutException exception =
                assertThrows(
                        HttpTimeoutException.class,

                        () -> executor.execute(

                                request("/stalled-body"),

                                Duration.ofMillis(1500),

                                DEFAULT_LIMIT
                        )
                );

        long elapsedMillis =
                TimeUnit.NANOSECONDS.toMillis(
                        System.nanoTime() - startedAt
                );

        assertEquals(
                0L,
                partialBodySent.getCount(),
                "Server must send partial body before timeout"
        );

        assertEquals(
                "HTTP execution deadline exceeded",
                exception.getMessage()
        );

        assertTrue(
                elapsedMillis < 5000,
                "Stalled response was not rejected promptly"
        );

        assertSanitized(exception);
    }

    // ==========================================
    // HTTP client request timeout
    // ==========================================

    @Test
    void shouldPreserveHttpTimeoutExceptionType() {

        server.createContext(
                "/request-timeout",
                exchange -> {

                    try {

                        awaitServerRelease();

                    } finally {

                        exchange.close();
                    }
                }
        );

        HttpRequest original =
                request("/request-timeout");

        HttpRequest timedRequest =
                HttpRequest.newBuilder()

                        .uri(original.uri())

                        .timeout(
                                Duration.ofMillis(500)
                        )

                        .GET()

                        .build();

        HttpTimeoutException exception =
                assertThrows(
                        HttpTimeoutException.class,

                        () -> executor.execute(

                                timedRequest,

                                DEFAULT_TIMEOUT,

                                DEFAULT_LIMIT
                        )
                );

        assertEquals(
                "HTTP request timed out",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Pre-existing thread interruption
    // ==========================================

    @Test
    void shouldNotSubmitPreInterruptedRequest() {

        configureResponse(
                "/interrupted",
                200,
                utf8("{}"),
                false
        );

        try {

            Thread.currentThread().interrupt();

            InterruptedException exception =
                    assertThrows(
                            InterruptedException.class,

                            () -> executor.execute(

                                    request("/interrupted"),

                                    DEFAULT_TIMEOUT,

                                    DEFAULT_LIMIT
                            )
                    );

            assertEquals(
                    "HTTP request interrupted",
                    exception.getMessage()
            );

            assertEquals(
                    0,
                    receivedRequests.get()
            );

            assertSanitized(exception);

        } finally {

            // Prevent interruption from leaking
            // into subsequent JUnit tests.

            Thread.interrupted();
        }
    }

    // ==========================================
    // Interruption while waiting
    // ==========================================

    @Test
    void shouldPropagateInterruptionDuringHttpExecution()
            throws Exception {

        CountDownLatch requestReceived =
                new CountDownLatch(1);

        AtomicReference<Throwable> outcome =
                new AtomicReference<>();

        server.createContext(
                "/interrupt-wait",
                exchange -> {

                    receivedRequests.incrementAndGet();

                    requestReceived.countDown();

                    try {

                        awaitServerRelease();

                    } finally {

                        exchange.close();
                    }
                }
        );

        Thread caller = new Thread(

                () -> {

                    try {

                        executor.execute(

                                request("/interrupt-wait"),

                                Duration.ofSeconds(8),

                                DEFAULT_LIMIT
                        );

                        outcome.set(
                                new AssertionError(
                                        "Request unexpectedly succeeded"
                                )
                        );

                    } catch (Throwable exception) {

                        outcome.set(exception);
                    }
                },

                "bounded-http-interruption-test"
        );

        caller.setDaemon(true);

        caller.start();

        try {

            assertTrue(
                    requestReceived.await(
                            3,
                            TimeUnit.SECONDS
                    ),
                    "Server did not receive request"
            );

            caller.interrupt();

            caller.join(3000);

            assertFalse(
                    caller.isAlive(),
                    "Caller did not respond to interruption"
            );

            InterruptedException exception =
                    assertInstanceOf(
                            InterruptedException.class,
                            outcome.get()
                    );

            assertEquals(
                    "HTTP request interrupted",
                    exception.getMessage()
            );

            assertSanitized(exception);

        } finally {

            releaseServer.countDown();

            caller.interrupt();

            caller.join(3000);
        }
    }

    // ==========================================
    // Incomplete HTTP responses
    // ==========================================

    @Test
    void shouldRejectTruncatedResponseBody() {

        server.createContext(
                "/truncated",
                exchange -> {

                    try {

                        // Advertise more bytes than the
                        // server will actually transmit.

                        exchange.sendResponseHeaders(
                                200,
                                100
                        );

                        exchange.getResponseBody()
                                .write(
                                        utf8("partial")
                                );

                    } finally {

                        exchange.close();
                    }
                }
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> executor.execute(

                                request("/truncated"),

                                DEFAULT_TIMEOUT,

                                DEFAULT_LIMIT
                        )
                );

        assertSanitized(exception);
    }

    // ==========================================
    // Sensitive response diagnostics
    // ==========================================

    @Test
    void shouldNotExposeOversizedResponseContents() {

        String fictionalSecret =
                "fictional-sensitive-credential";

        byte[] oversizedBody =
                utf8(
                        fictionalSecret.repeat(1000)
                );

        configureResponse(
                "/sensitive",
                200,
                oversizedBody,
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> executor.execute(

                                request("/sensitive"),

                                DEFAULT_TIMEOUT,

                                DEFAULT_LIMIT
                        )
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Recovery after rejected response
    // ==========================================

    @Test
    void shouldExecuteHealthyRequestAfterOversizedResponse()
            throws Exception {

        configureResponse(
                "/oversized",
                200,
                payload(32768),
                false
        );

        configureResponse(
                "/healthy",
                200,
                utf8("{\"status\":\"UP\"}"),
                false
        );

        assertThrows(
                IOException.class,

                () -> executor.execute(

                        request("/oversized"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                )
        );

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/healthy"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertEquals(
                200,
                response.statusCode()
        );

        assertArrayEquals(
                utf8("{\"status\":\"UP\"}"),
                response.body()
        );

        assertEquals(
                2,
                receivedRequests.get()
        );
    }

    @Test
    void shouldExecuteHealthyRequestAfterTimeout()
            throws Exception {

        server.createContext(
                "/timeout",
                exchange -> {

                    try {

                        awaitServerRelease();

                    } finally {

                        exchange.close();
                    }
                }
        );

        configureResponse(
                "/healthy",
                200,
                utf8("{}"),
                false
        );

        assertThrows(
                HttpTimeoutException.class,

                () -> executor.execute(

                        request("/timeout"),

                        Duration.ofMillis(1000),

                        DEFAULT_LIMIT
                )
        );

        releaseServer.countDown();

        HttpResponse<byte[]> response =
                executor.execute(

                        request("/healthy"),

                        DEFAULT_TIMEOUT,

                        DEFAULT_LIMIT
                );

        assertEquals(
                200,
                response.statusCode()
        );

        assertArrayEquals(
                utf8("{}"),
                response.body()
        );
    }
}