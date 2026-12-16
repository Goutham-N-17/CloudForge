package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.route.RouteKey;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimitingDispatcherTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC);
    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final RouteKey API = new RouteKey("demo", "api");
    private static final RouteKey OPEN = new RouteKey("demo", "open");
    private static final long SECOND = 1_000_000_000L;

    private final HttpClient client = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final AtomicLong now = new AtomicLong(SECOND);
    private final List<String> forwarded = new CopyOnWriteArrayList<>();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private GatewayServer gateway;

    @AfterEach
    void stop() {
        if (gateway != null) {
            gateway.close();
        }
    }

    @Test
    void shouldAnswerTooManyRequestsWithoutReachingTheBackend() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        assertEquals(200, send("/apps/demo/web/").statusCode());
        assertEquals(200, send("/apps/demo/web/a?b=c").statusCode());

        HttpResponse<String> refused = send("/apps/demo/web/");

        assertEquals(429, refused.statusCode());
        assertEquals("1", refused.headers().firstValue("Retry-After").orElseThrow());
        assertEquals("no-store", refused.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(refused.body());
        assertEquals(GatewayError.RATE_LIMITED.name(), body.get("code").asText());
        assertEquals(GatewayError.RATE_LIMITED.message(), body.get("message").asText());
        assertEquals(4, body.size());
        assertTrue(!refused.body().contains("127.0.0.1"));
        assertEquals(List.of("demo/web", "demo/web"), forwarded);
    }

    @Test
    void shouldGiveEveryRouteItsOwnBudget() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        send("/apps/demo/web/");
        send("/apps/demo/web/");

        assertEquals(429, send("/apps/demo/web/").statusCode());
        assertEquals(200, send("/apps/demo/api/").statusCode());
        assertEquals(200, send("/apps/demo/api/").statusCode());
        assertEquals(429, send("/apps/demo/api/").statusCode());
    }

    @Test
    void shouldNotLimitARouteWhoseLimitIsOff() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        for (int i = 0; i < 10; i++) {
            assertEquals(200, send("/apps/demo/open/").statusCode());
        }
    }

    @Test
    void shouldAnswerUnknownRoutesWithoutTakingATokenOrForwarding() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        for (int i = 0; i < 5; i++) {
            assertEquals(404, send("/apps/demo/missing/").statusCode());
        }

        assertEquals(200, send("/apps/demo/web/").statusCode());
        assertEquals(List.of("demo/web"), forwarded);
    }

    @Test
    void shouldIgnoreSpoofedForwardedHeadersFromAnUntrustedClient() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        assertEquals(200, send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.1").statusCode());
        assertEquals(200, send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.2").statusCode());
        assertEquals(429, send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.3").statusCode());
    }

    @Test
    void shouldChargeTheForwardedClientOfATrustedProxy() throws Exception {

        start(new ClientIdentity(Set.of(ClientIdentity.parseLiteral("127.0.0.1").orElseThrow())), 100);

        send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.1");
        send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.1");

        assertEquals(429, send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.1").statusCode());
        assertEquals(200, send("/apps/demo/web/", "X-Forwarded-For", "198.51.100.2").statusCode());
        assertEquals(200, send("/apps/demo/web/").statusCode());
    }

    @Test
    void shouldServeAgainOnceTheBucketRefills() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        send("/apps/demo/web/");
        send("/apps/demo/web/");
        assertEquals(429, send("/apps/demo/web/").statusCode());

        now.addAndGet(SECOND / 2);

        assertEquals(200, send("/apps/demo/web/").statusCode());
        assertEquals(429, send("/apps/demo/web/").statusCode());
    }

    @Test
    void shouldPassNoMoreThanTheBudgetForConcurrentRequests() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        AtomicInteger ok = new AtomicInteger();
        AtomicInteger limited = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(8);

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < 8; t++) {
                futures.add(threads.submit(() -> {
                    go.await();
                    for (int i = 0; i < 5; i++) {
                        int status = send("/apps/demo/web/").statusCode();
                        (status == 200 ? ok : limited).incrementAndGet();
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }

        assertEquals(2, ok.get());
        assertEquals(38, limited.get());
        assertEquals(2, forwarded.size());
    }

    @Test
    void shouldKeepAnsweringHealthChecksWhileLimited() throws Exception {

        start(ClientIdentity.peerOnly(), 100);

        for (int i = 0; i < 5; i++) {
            send("/apps/demo/web/");
        }

        assertEquals(200, send("/gateway/health").statusCode());
    }

    private void start(ClientIdentity identity, int maxKeys) throws Exception {

        ErrorResponses errors = new ErrorResponses(CLOCK);
        RateLimitPolicies policies = new RateLimitPolicies(
                Optional.of(RateLimitPolicy.perSecond(2, 2)),
                Map.of(OPEN, Optional.empty()));
        RouteDispatcher backend = (exchange, request) -> {
            forwarded.add(request.route().toString());
            exchange.sendResponseHeaders(200, -1);
            return true;
        };

        gateway = GatewayServer.start(new InetSocketAddress("127.0.0.1", 0), 16,
                new RateLimitingDispatcher(route -> Set.of(WEB, API, OPEN).contains(route), policies,
                        new RateLimiter(now::get, maxKeys), identity, errors, backend),
                errors, logs::add, Duration.ZERO);
    }

    private HttpResponse<String> send(String target, String... headers) throws Exception {

        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + gateway.address().getPort() + target))
                .timeout(Duration.ofSeconds(30));

        if (headers.length > 0) {
            request.headers(headers);
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
