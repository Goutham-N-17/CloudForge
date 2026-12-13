
package com.cloudforge.controlplane.command.e2e;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AgentFaultInjectionProxyTest {

    // ========================================================
    // A. Test configuration
    // ========================================================

    private static final String CLAIM_PATH =
            "/api/v1/agents/test-node/commands/claim";

    private static final String RESULT_PATH =
            "/api/v1/agents/test-node/commands/test-command/result";

    private static final String HEARTBEAT_PATH =
            "/api/v1/agents/test-node/heartbeat";

    private static final String TEST_AUTHORIZATION =
            "Bearer test-only-credential";

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(10);

    private static final Duration WAIT_TIMEOUT =
            Duration.ofSeconds(5);

    // ========================================================
    // B. Isolated test state
    // ========================================================

    private HttpServer upstreamServer;

    private URI upstreamEndpoint;

    private final AtomicInteger claimRequests =
            new AtomicInteger();

    private final AtomicInteger resultRequests =
            new AtomicInteger();

    private final AtomicInteger heartbeatRequests =
            new AtomicInteger();

    private final AtomicReference<CapturedRequest> lastClaim =
            new AtomicReference<>();

    private final AtomicReference<CapturedRequest> lastResult =
            new AtomicReference<>();

    private record CapturedRequest(
            String method,
            String uri,
            String authorization,
            String contentType,
            String body
    ) {
    }

    // ========================================================
    // C. Local upstream HTTP fixture
    // ========================================================

    @BeforeEach
    void startUpstream() throws IOException {

        upstreamServer = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        upstreamServer.createContext(
                "/",
                this::handleUpstreamRequest
        );

        upstreamServer.start();

        upstreamEndpoint = URI.create(
                "http://127.0.0.1:"
                        + upstreamServer.getAddress().getPort()
        );
    }

    @AfterEach
    void stopUpstream() {

        if (upstreamServer != null) {

            upstreamServer.stop(0);
        }
    }

    private void handleUpstreamRequest(
            HttpExchange exchange
    ) throws IOException {

        try {

            String body;

            try (var input = exchange.getRequestBody()) {

                body = new String(
                        input.readAllBytes(),
                        StandardCharsets.UTF_8
                );
            }

            CapturedRequest captured =
                    new CapturedRequest(

                            exchange.getRequestMethod(),

                            exchange.getRequestURI()
                                    .toASCIIString(),

                            exchange.getRequestHeaders()
                                    .getFirst("Authorization"),

                            exchange.getRequestHeaders()
                                    .getFirst("Content-Type"),

                            body
                    );

            String path =
                    exchange.getRequestURI().getPath();

            switch (path) {

                case CLAIM_PATH -> {

                    lastClaim.set(captured);

                    claimRequests.incrementAndGet();

                    respond(
                            exchange,
                            200,
                            "{\"claimed\":true}"
                    );
                }

                case RESULT_PATH -> {

                    lastResult.set(captured);

                    resultRequests.incrementAndGet();

                    respond(
                            exchange,
                            200,
                            "{\"accepted\":true}"
                    );
                }

                case HEARTBEAT_PATH -> {

                    heartbeatRequests.incrementAndGet();

                    exchange.sendResponseHeaders(
                            204,
                            -1
                    );
                }

                default -> respond(
                        exchange,
                        404,
                        "{\"error\":\"not_found\"}"
                );
            }

        } finally {

            exchange.close();
        }
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String body
    ) throws IOException {

        byte[] bytes = body.getBytes(
                StandardCharsets.UTF_8
        );

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );

        exchange.getResponseHeaders().set(
                "X-Test-Upstream",
                "verified"
        );

        exchange.sendResponseHeaders(
                status,
                bytes.length
        );

        exchange.getResponseBody().write(bytes);
    }

    // ========================================================
    // D. HTTP client helpers
    // ========================================================

    private static HttpClient createClient() {

        return HttpClient.newBuilder()

                .version(HttpClient.Version.HTTP_1_1)

                .connectTimeout(Duration.ofSeconds(3))

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .build();
    }

    private static HttpRequest post(
            URI origin,
            String path,
            String body
    ) {

        return HttpRequest.newBuilder()

                .uri(origin.resolve(path))

                .timeout(REQUEST_TIMEOUT)

                .header(
                        "Authorization",
                        TEST_AUTHORIZATION
                )

                .header(
                        "Content-Type",
                        "application/json"
                )

                .POST(
                        HttpRequest.BodyPublishers
                                .ofString(body)
                )

                .build();
    }

    // ========================================================
    // E. Normal forwarding
    // ========================================================

    @Test
    void shouldPreserveRequestAndResponse()
            throws Exception {

        try (
                HttpClient client = createClient();

                AgentFaultInjectionProxy proxy =
                        new AgentFaultInjectionProxy(
                                upstreamEndpoint
                        )
        ) {

            String body = "{\"requested\":1}";

            String path = CLAIM_PATH + "?limit=1";

            var response = client.send(

                    post(
                            proxy.endpoint(),
                            path,
                            body
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    1,
                    claimRequests.get()
            );

            CapturedRequest captured =
                    lastClaim.get();

            assertNotNull(captured);

            assertAll(
                    "Forwarded request",

                    () -> assertEquals(
                            "POST",
                            captured.method()
                    ),

                    () -> assertEquals(
                            path,
                            captured.uri()
                    ),

                    () -> assertEquals(
                            TEST_AUTHORIZATION,
                            captured.authorization()
                    ),

                    () -> assertEquals(
                            "application/json",
                            captured.contentType()
                    ),

                    () -> assertEquals(
                            body,
                            captured.body()
                    )
            );

            assertAll(
                    "Forwarded response",

                    () -> assertEquals(
                            200,
                            response.statusCode()
                    ),

                    () -> assertEquals(
                            "{\"claimed\":true}",
                            response.body()
                    ),

                    () -> assertEquals(
                            "application/json",

                            response.headers()
                                    .firstValue("Content-Type")
                                    .orElseThrow()
                    ),

                    () -> assertEquals(
                            "verified",

                            response.headers()
                                    .firstValue("X-Test-Upstream")
                                    .orElseThrow()
                    )
            );
        }
    }

    // ========================================================
    // F. Empty response forwarding
    // ========================================================

    @Test
    void shouldPreserveNoContentResponse()
            throws Exception {

        try (
                HttpClient client = createClient();

                AgentFaultInjectionProxy proxy =
                        new AgentFaultInjectionProxy(
                                upstreamEndpoint
                        )
        ) {

            var response = client.send(

                    post(
                            proxy.endpoint(),
                            HEARTBEAT_PATH,
                            "{}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    204,
                    response.statusCode()
            );

            assertEquals(
                    "",
                    response.body()
            );

            assertEquals(
                    1,
                    heartbeatRequests.get()
            );
        }
    }

    // ========================================================
    // G. Deterministic fault injection
    // ========================================================

    @Test
    void shouldHoldFirstResultAndForwardSubsequentTraffic()
            throws Exception {

        try (
                HttpClient client = createClient();

                AgentFaultInjectionProxy proxy =
                        new AgentFaultInjectionProxy(
                                upstreamEndpoint
                        )
        ) {

            // 1. Submit the first result asynchronously.

            var heldRequest = client.sendAsync(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            "{\"attempt\":1}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            // 2. Wait until the proxy intercepts the result.

            proxy.awaitResultHeld(WAIT_TIMEOUT);

            assertEquals(
                    0,
                    resultRequests.get(),
                    "Intercepted result must not reach upstream"
            );

            assertFalse(
                    heldRequest.isDone(),
                    "Intercepted result must remain outstanding"
            );

            // 3. Heartbeat traffic must continue normally.

            var heartbeat = client.send(

                    post(
                            proxy.endpoint(),
                            HEARTBEAT_PATH,
                            "{}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    204,
                    heartbeat.statusCode()
            );

            assertEquals(
                    1,
                    heartbeatRequests.get()
            );

            assertEquals(
                    0,
                    resultRequests.get()
            );

            // 4. Drop the intercepted result.

            proxy.dropHeldResult();

            ExecutionException failure = assertThrows(

                    ExecutionException.class,

                    () -> heldRequest.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertInstanceOf(
                    IOException.class,
                    failure.getCause()
            );

            assertEquals(
                    0,
                    resultRequests.get(),
                    "Dropped result must never reach upstream"
            );

            // 5. A subsequent result must pass normally.

            var subsequentResult = client.send(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            "{\"attempt\":2}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    200,
                    subsequentResult.statusCode()
            );

            assertEquals(
                    "{\"accepted\":true}",
                    subsequentResult.body()
            );

            assertEquals(
                    1,
                    resultRequests.get()
            );

            assertNotNull(
                    lastResult.get()
            );

            assertEquals(
                    "{\"attempt\":2}",
                    lastResult.get().body()
            );
        }
    }

    // ========================================================
    // H. Resource cleanup
    // ========================================================

    @Test
    void shouldReleaseHeldRequestWhenClosed()
            throws Exception {

        try (HttpClient client = createClient()) {

            AgentFaultInjectionProxy proxy =
                    new AgentFaultInjectionProxy(
                            upstreamEndpoint
                    );

            try {

                var heldRequest = client.sendAsync(

                        post(
                                proxy.endpoint(),
                                RESULT_PATH,
                                "{\"attempt\":1}"
                        ),

                        HttpResponse.BodyHandlers.ofString()
                );

                proxy.awaitResultHeld(WAIT_TIMEOUT);

                assertFalse(
                        heldRequest.isDone()
                );

                proxy.close();

                ExecutionException failure = assertThrows(

                        ExecutionException.class,

                        () -> heldRequest.get(
                                5,
                                TimeUnit.SECONDS
                        )
                );

                assertInstanceOf(
                        IOException.class,
                        failure.getCause()
                );

                assertEquals(
                        0,
                        resultRequests.get()
                );

                // Repeated cleanup must be harmless.

                assertDoesNotThrow(
                        proxy::close
                );

            } finally {

                proxy.close();
            }
        }
    }

    // ========================================================
    // I. Upstream endpoint validation
    // ========================================================

    @Test
    void shouldRejectUnsupportedUpstreamOrigins() {

        for (String origin : new String[] {

                "http://192.0.2.1:8080",

                "https://127.0.0.1:8080",

                "http://127.0.0.1",

                "http://127.0.0.1:8080/path",

                "http://127.0.0.1:8080?query=test",

                "http://127.0.0.1:8080#fragment",

                "http://user@127.0.0.1:8080"
        }) {

            assertThrows(

                    IllegalArgumentException.class,

                    () -> new AgentFaultInjectionProxy(
                            URI.create(origin)
                    )
            );
        }
    }


    // ========================================================
    // J. Successful upstream response interception
    // ========================================================

    @Test
    void shouldHoldSuccessfulUpstreamResultResponse()
            throws Exception {

        try (
                HttpClient client = createClient();

                AgentFaultInjectionProxy proxy =
                        new AgentFaultInjectionProxy(
                                upstreamEndpoint,

                                AgentFaultInjectionProxy.FaultMode
                                        .HOLD_AFTER_UPSTREAM_SUCCESS
                        )
        ) {

            // ------------------------------------------------
            // 1. Submit a result asynchronously.
            // ------------------------------------------------

            String originalBody = "{\"attempt\":1}";

            var heldResponse = client.sendAsync(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            originalBody
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            // ------------------------------------------------
            // 2. Wait until the successful upstream response
            //    has been intercepted.
            // ------------------------------------------------

            proxy.awaitResultHeld(WAIT_TIMEOUT);

            // ------------------------------------------------
            // 3. Verify that upstream received the result.
            // ------------------------------------------------

            assertEquals(
                    1,
                    resultRequests.get(),

                    "Result must reach upstream before interception"
            );

            CapturedRequest captured = lastResult.get();

            assertNotNull(captured);

            assertAll(
                    "Forwarded result request",

                    () -> assertEquals(
                            "POST",
                            captured.method()
                    ),

                    () -> assertEquals(
                            RESULT_PATH,
                            captured.uri()
                    ),

                    () -> assertEquals(
                            TEST_AUTHORIZATION,
                            captured.authorization()
                    ),

                    () -> assertEquals(
                            "application/json",
                            captured.contentType()
                    ),

                    () -> assertEquals(
                            originalBody,
                            captured.body()
                    )
            );

            // The upstream server accepted the request,
            // but the client has not received its response.

            assertFalse(
                    heldResponse.isDone(),

                    "Successful upstream response must remain held"
            );

            // ------------------------------------------------
            // 4. Verify independent heartbeat communication.
            // ------------------------------------------------

            var heartbeat = client.send(

                    post(
                            proxy.endpoint(),
                            HEARTBEAT_PATH,
                            "{}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    204,
                    heartbeat.statusCode()
            );

            assertEquals(
                    "",
                    heartbeat.body()
            );

            assertEquals(
                    1,
                    heartbeatRequests.get()
            );

            assertEquals(
                    1,
                    resultRequests.get()
            );

            assertFalse(
                    heldResponse.isDone(),

                    "Heartbeat must not release held response"
            );

            // ------------------------------------------------
            // 5. Drop the successful result response.
            // ------------------------------------------------

            proxy.dropHeldResult();

            ExecutionException failure = assertThrows(

                    ExecutionException.class,

                    () -> heldResponse.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertInstanceOf(
                    IOException.class,
                    failure.getCause()
            );

            // ------------------------------------------------
            // 6. Verify that the original upstream request
            //    was not automatically repeated.
            // ------------------------------------------------

            assertEquals(
                    1,
                    resultRequests.get(),

                    "Dropping the response must not repeat the request"
            );

            assertEquals(
                    originalBody,
                    lastResult.get().body()
            );

            // ------------------------------------------------
            // 7. Verify that subsequent results pass normally.
            // ------------------------------------------------

            String subsequentBody = "{\"attempt\":2}";

            var subsequentResponse = client.send(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            subsequentBody
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    200,
                    subsequentResponse.statusCode()
            );

            assertEquals(
                    "{\"accepted\":true}",
                    subsequentResponse.body()
            );

            assertEquals(
                    "verified",

                    subsequentResponse.headers()
                            .firstValue("X-Test-Upstream")
                            .orElseThrow()
            );

            assertEquals(
                    2,
                    resultRequests.get()
            );

            assertNotNull(
                    lastResult.get()
            );

            assertEquals(
                    subsequentBody,
                    lastResult.get().body()
            );
        }
    }

    // ========================================================
    // K. Unsuccessful upstream response forwarding
    // ========================================================

    @Test
    void shouldForwardUnsuccessfulUpstreamResultResponse()
            throws Exception {

        // Register a more specific HTTP context to override
        // result handling for this isolated test.
        //
        // The first result returns HTTP 409.
        // The second result returns HTTP 200.

        upstreamServer.createContext(

                RESULT_PATH,

                exchange -> {

                    try {

                        try (var input =
                                     exchange.getRequestBody()) {

                            input.readAllBytes();
                        }

                        int received =
                                resultRequests.incrementAndGet();

                        if (received == 1) {

                            respond(

                                    exchange,

                                    409,

                                    "{\"error\":\"conflict\"}"
                            );

                        } else {

                            respond(

                                    exchange,

                                    200,

                                    "{\"accepted\":true}"
                            );
                        }

                    } finally {

                        exchange.close();
                    }
                }
        );

        try (
                HttpClient client = createClient();

                AgentFaultInjectionProxy proxy =
                        new AgentFaultInjectionProxy(
                                upstreamEndpoint,

                                AgentFaultInjectionProxy.FaultMode
                                        .HOLD_AFTER_UPSTREAM_SUCCESS
                        )
        ) {

            // ------------------------------------------------
            // 1. Unsuccessful upstream responses must be
            //    forwarded rather than intercepted.
            // ------------------------------------------------

            var rejectedResponse = client.send(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            "{\"attempt\":1}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertAll(
                    "Unsuccessful upstream response",

                    () -> assertEquals(
                            409,
                            rejectedResponse.statusCode()
                    ),

                    () -> assertEquals(
                            "{\"error\":\"conflict\"}",
                            rejectedResponse.body()
                    ),

                    () -> assertEquals(
                            "verified",

                            rejectedResponse.headers()
                                    .firstValue("X-Test-Upstream")
                                    .orElseThrow()
                    ),

                    () -> assertEquals(
                            1,
                            resultRequests.get()
                    )
            );

            // ------------------------------------------------
            // 2. The interception opportunity is single-use.
            //
            // The first matching result request consumed it,
            // even though its upstream response was rejected.
            //
            // The subsequent successful response must therefore
            // be forwarded normally.
            // ------------------------------------------------

            var successfulResponse = client.send(

                    post(
                            proxy.endpoint(),
                            RESULT_PATH,
                            "{\"attempt\":2}"
                    ),

                    HttpResponse.BodyHandlers.ofString()
            );

            assertEquals(
                    200,
                    successfulResponse.statusCode()
            );

            assertEquals(
                    "{\"accepted\":true}",
                    successfulResponse.body()
            );

            assertEquals(
                    2,
                    resultRequests.get()
            );
        }
    }
}
