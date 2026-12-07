package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.json.AgentJson;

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
import java.net.http.HttpTimeoutException;

import java.nio.charset.StandardCharsets;

import java.time.Duration;

import java.util.Arrays;
import java.util.HexFormat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneResponseSecurityTest {

    private static final String HEALTH_ENDPOINT =
            "/api/v1/health";

    private static final int MAXIMUM_RESPONSE_BYTES =
            16 * 1024;

    private static final Duration DEFAULT_TIMEOUT =
            Duration.ofSeconds(3);

    private HttpServer server;

    private ExecutorService serverWorkers;

    private CountDownLatch releaseServer;

    private AtomicInteger receivedRequests;

    // ==========================================
    // Test environment lifecycle
    // ==========================================

    @BeforeEach
    void setUp() throws IOException {

        receivedRequests = new AtomicInteger();

        releaseServer = new CountDownLatch(1);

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
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        if (releaseServer != null) {

            releaseServer.countDown();
        }

        try {

            if (server != null) {

                server.stop(0);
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

    // ==========================================
    // Reusable helpers
    // ==========================================

    private ControlPlaneClient createClient() {

        return createClient(DEFAULT_TIMEOUT);
    }

    private ControlPlaneClient createClient(
            Duration timeout
    ) {

        URI controlPlaneUrl = URI.create(

                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        AgentConfig config =
                new AgentConfig(

                        controlPlaneUrl,

                        Duration.ofSeconds(2),

                        timeout
                );

        return new ControlPlaneClient(

                config,

                AgentJson.createMapper()
        );
    }

    private static byte[] utf8(String value) {

        return value.getBytes(
                StandardCharsets.UTF_8
        );
    }

    private static byte[] hex(String value) {

        return HexFormat.of().parseHex(
                value.replace(" ", "")
        );
    }

    private static byte[] concatenate(
            byte[] first,
            byte[] second
    ) {

        byte[] result =
                Arrays.copyOf(
                        first,
                        first.length + second.length
                );

        System.arraycopy(
                second,
                0,
                result,
                first.length,
                second.length
        );

        return result;
    }

    private static byte[] sizedHealthResponse(
            int totalBytes
    ) {

        String prefix =
                "{\"status\":\"UP\",\"padding\":\"";

        String suffix = "\"}";

        int overhead =
                utf8(prefix).length
                        + utf8(suffix).length;

        if (totalBytes < overhead) {

            throw new IllegalArgumentException(
                    "Requested response size is too small"
            );
        }

        String body =
                prefix

                        + "A".repeat(
                                totalBytes - overhead
                        )

                        + suffix;

        byte[] result = utf8(body);

        assertEquals(
                totalBytes,
                result.length
        );

        return result;
    }

    private void configureResponse(
            int status,
            byte[] body,
            boolean chunked
    ) {

        server.createContext(

                HEALTH_ENDPOINT,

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
    // Existing successful health-check contract
    // ==========================================

    @Test
    void shouldAcceptHealthyResponse()
            throws Exception {

        configureResponse(
                200,
                utf8("{\"status\":\"UP\"}"),
                false
        );

        assertTrue(
                createClient().checkHealth()
        );

        assertEquals(
                1,
                receivedRequests.get()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"status\":\"DOWN\"}",
            "{\"status\":\"UNKNOWN\"}",
            "{\"status\":\"up\"}",
            "{}",
            "{\"status\":null}",
            "{\"status\":123}",
            "{\"status\":true}",
            "[]",
            "null"
    })
    void shouldPreserveUnhealthyResponseBehavior(
            String body
    ) throws Exception {

        configureResponse(
                200,
                utf8(body),
                false
        );

        assertFalse(
                createClient().checkHealth()
        );
    }

    @Test
    void shouldAcceptUnicodeHealthResponse()
            throws Exception {

        configureResponse(

                200,

                utf8(
                        "{\"status\":\"UP\","
                                + "\"message\":\""
                                + "\u20B9-\uD83D\uDE00"
                                + "\"}"
                ),

                false
        );

        assertTrue(
                createClient().checkHealth()
        );
    }

    // ==========================================
    // Fixed-length response size protection
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            1024,
            4096,
            8192,
            16383,
            16384
    })
    void shouldAcceptFixedLengthResponseWithinLimit(
            int size
    ) throws Exception {

        configureResponse(

                200,

                sizedHealthResponse(size),

                false
        );

        assertTrue(
                createClient().checkHealth()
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

                200,

                sizedHealthResponse(size),

                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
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
    // Chunked response size protection
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            1024,
            8192,
            16384
    })
    void shouldAcceptChunkedResponseWithinLimit(
            int size
    ) throws Exception {

        configureResponse(

                200,

                sizedHealthResponse(size),

                true
        );

        assertTrue(
                createClient().checkHealth()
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

                200,

                sizedHealthResponse(size),

                true
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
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
    // Strict UTF-8 integration
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "FF",
            "C3 28",
            "E2 82",
            "C0 AF",
            "ED A0 80",
            "F4 90 80 80"
    })
    void shouldRejectMalformedUtf8(
            String invalidSequence
    ) {

        byte[] prefix =
                utf8(
                        "{\"status\":\"UP\","
                                + "\"message\":\""
                );

        byte[] malformedBody =
                concatenate(

                        concatenate(
                                prefix,
                                hex(invalidSequence)
                        ),

                        utf8("\"}")
                );

        configureResponse(
                200,
                malformedBody,
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(
                "HTTP response contains invalid UTF-8",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    @Test
    void shouldRejectLeadingUtf8ByteOrderMark() {

        byte[] body =
                concatenate(

                        hex("EF BB BF"),

                        utf8("{\"status\":\"UP\"}")
                );

        configureResponse(
                200,
                body,
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(

                "HTTP response contains an unexpected "
                        + "byte order mark",

                exception.getMessage()
        );

        assertSanitized(exception);
    }

    @Test
    void shouldAcceptInternalUnicodeByteOrderMark()
            throws Exception {

        configureResponse(

                200,

                utf8(
                        "{\"status\":\"UP\","
                                + "\"message\":\""
                                + "Cloud\uFEFFForge\"}"
                ),

                false
        );

        assertTrue(
                createClient().checkHealth()
        );
    }

    // ==========================================
    // Strict JSON parser integration
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{",
            "{\"status\":",
            "{\"status\":\"UP\",}",
            "not-json",
            "{\"status\":\"UP\"} {}",
            "{\"status\":\"UP\"} true",
            "{\"status\":\"UP\",\"status\":\"DOWN\"}",
            "{\"status\":\"DOWN\",\"status\":\"UP\"}"
    })
    void shouldRejectInvalidOrAmbiguousJson(
            String body
    ) {

        configureResponse(
                200,
                utf8(body),
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(
                "Invalid health response JSON",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // HTTP status handling
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            201,
            400,
            401,
            403,
            409,
            500,
            503
    })
    void shouldRejectNonSuccessfulHealthStatus(
            int status
    ) {

        configureResponse(

                status,

                utf8(
                        "{\"status\":\"UP\","
                                + "\"message\":\"fictional-secret\"}"
                ),

                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(

                "Health check failed with HTTP status "
                        + status,

                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains("fictional-secret")
        );

        assertSanitized(exception);
    }

    @Test
    void shouldCheckStatusBeforeUtf8Decoding() {

        configureResponse(
                500,
                hex("FF"),
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(

                "Health check failed with HTTP status 500",

                exception.getMessage()
        );
    }

    @Test
    void shouldEnforceSizeLimitOnErrorResponses() {

        configureResponse(

                500,

                sizedHealthResponse(
                        MAXIMUM_RESPONSE_BYTES + 1
                ),

                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(
                "HTTP response could not be completed",
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Truncated response protection
    // ==========================================

    @Test
    void shouldRejectTruncatedHealthResponse() {

        server.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    receivedRequests.incrementAndGet();

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                100
                        );

                        exchange.getResponseBody()
                                .write(
                                        utf8(
                                                "{\"status\":\"UP\"}"
                                        )
                                );

                    } finally {

                        exchange.close();
                    }
                }
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertSanitized(exception);
    }

    // ==========================================
    // Stalled response body
    // ==========================================

    @Test
    void shouldRejectStalledHealthResponse()
            throws Exception {

        CountDownLatch partialBodySent =
                new CountDownLatch(1);

        server.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    receivedRequests.incrementAndGet();

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                100
                        );

                        exchange.getResponseBody()
                                .write(
                                        utf8(
                                                "{\"status\":"
                                        )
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

        ControlPlaneClient client =
                createClient(
                        Duration.ofMillis(1500)
                );

        long startedAt = System.nanoTime();

        HttpTimeoutException exception =
                assertThrows(

                        HttpTimeoutException.class,

                        client::checkHealth
                );

        long elapsedMillis =
                TimeUnit.NANOSECONDS.toMillis(

                        System.nanoTime() - startedAt
                );

        assertEquals(
                0L,
                partialBodySent.getCount(),
                "Server must send partial response first"
        );

        assertTrue(

                elapsedMillis < 5000,

                "Stalled response exceeded deadline tolerance"
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Continuously streamed response protection
    // ==========================================

    @Test
    void shouldEnforceDeadlineOnSlowStreamingResponse() {

        AtomicInteger transmittedChunks =
                new AtomicInteger();

        server.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    receivedRequests.incrementAndGet();

                    try {

                        exchange.sendResponseHeaders(
                                200,
                                0
                        );

                        for (int index = 0;
                             index < 30;
                             index++) {

                            exchange.getResponseBody()
                                    .write(
                                            utf8(" ")
                                    );

                            exchange.getResponseBody()
                                    .flush();

                            transmittedChunks.incrementAndGet();

                            if (releaseServer.await(
                                    100,
                                    TimeUnit.MILLISECONDS
                            )) {

                                break;
                            }
                        }

                    } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                    } finally {

                        exchange.close();
                    }
                }
        );

        ControlPlaneClient client =
                createClient(
                        Duration.ofMillis(1500)
                );

        long startedAt = System.nanoTime();

        HttpTimeoutException exception =
                assertThrows(

                        HttpTimeoutException.class,

                        client::checkHealth
                );

        long elapsedMillis =
                TimeUnit.NANOSECONDS.toMillis(

                        System.nanoTime() - startedAt
                );

        assertTrue(

                transmittedChunks.get() >= 2,

                "Server must transmit multiple chunks"
        );

        assertTrue(

                transmittedChunks.get() < 30,

                "Response must not complete before timeout"
        );

        assertTrue(

                elapsedMillis < 5000,

                "Overall streaming deadline was not enforced"
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Sensitive diagnostic protection
    // ==========================================

    @Test
    void shouldNotExposeSensitiveMalformedJson() {

        String fictionalSecret =
                "fictional-sensitive-node-credential";

        configureResponse(

                200,

                utf8(
                        "{\"credential\":\""
                                + fictionalSecret
                ),

                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(
                "Invalid health response JSON",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertSanitized(exception);
    }

    @Test
    void shouldNotExposeSensitiveMalformedUtf8() {

        String fictionalSecret =
                "fictional-sensitive-response";

        byte[] body =
                concatenate(

                        utf8(fictionalSecret),

                        hex("FF")
                );

        configureResponse(
                200,
                body,
                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertEquals(
                "HTTP response contains invalid UTF-8",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertSanitized(exception);
    }

    @Test
    void shouldNotExposeSensitiveOversizedResponse() {

        String fictionalSecret =
                "fictional-sensitive-enrollment-data";

        configureResponse(

                200,

                utf8(
                        fictionalSecret.repeat(1000)
                ),

                false
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> createClient().checkHealth()
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Recovery after rejected responses
    // ==========================================

    @Test
    void shouldRecoverAfterOversizedHealthResponse()
            throws Exception {

        server.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    int requestNumber =
                            receivedRequests.incrementAndGet();

                    if (requestNumber == 1) {

                        respond(

                                exchange,

                                200,

                                sizedHealthResponse(32768),

                                false
                        );

                    } else {

                        respond(

                                exchange,

                                200,

                                utf8("{\"status\":\"UP\"}"),

                                false
                        );
                    }
                }
        );

        ControlPlaneClient client =
                createClient();

        assertThrows(

                IOException.class,

                client::checkHealth
        );

        assertTrue(
                client.checkHealth()
        );

        assertEquals(
                2,
                receivedRequests.get()
        );
    }

    @Test
    void shouldRecoverAfterMalformedUtf8Response()
            throws Exception {

        server.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    int requestNumber =
                            receivedRequests.incrementAndGet();

                    byte[] body =
                            requestNumber == 1

                                    ? hex("FF")

                                    : utf8(
                                            "{\"status\":\"UP\"}"
                                    );

                    respond(

                            exchange,

                            200,

                            body,

                            false
                    );
                }
        );

        ControlPlaneClient client =
                createClient();

        IOException exception =
                assertThrows(

                        IOException.class,

                        client::checkHealth
                );

        assertEquals(
                "HTTP response contains invalid UTF-8",
                exception.getMessage()
        );

        assertTrue(
                client.checkHealth()
        );

        assertEquals(
                2,
                receivedRequests.get()
        );
    }
}