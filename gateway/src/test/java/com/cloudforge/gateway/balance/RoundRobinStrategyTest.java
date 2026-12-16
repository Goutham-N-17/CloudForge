package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundRobinStrategyTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final RouteKey API = new RouteKey("demo", "api");

    private final RoundRobinStrategy strategy = new RoundRobinStrategy();

    @Test
    void shouldRotateThroughAFixedSetInOrder() {

        List<Backend> backends = backends(3);
        List<Backend> chosen = new ArrayList<>();

        for (int i = 0; i < 7; i++) {
            chosen.add(strategy.choose(WEB, backends));
        }

        assertEquals(List.of(
                backends.get(0), backends.get(1), backends.get(2),
                backends.get(0), backends.get(1), backends.get(2),
                backends.get(0)
        ), chosen);
    }

    @Test
    void shouldAlwaysChooseASingleBackend() {

        List<Backend> backends = backends(1);

        for (int i = 0; i < 5; i++) {
            assertEquals(backends.getFirst(), strategy.choose(WEB, backends));
        }

        assertEquals(0, strategy.trackedRoutes());
    }

    @Test
    void shouldKeepAnIndependentRotationPerRoute() {

        List<Backend> web = backends(2);
        List<Backend> api = backends(2);

        assertEquals(web.get(0), strategy.choose(WEB, web));
        assertEquals(api.get(0), strategy.choose(API, api));
        assertEquals(web.get(1), strategy.choose(WEB, web));
        assertEquals(web.get(0), strategy.choose(WEB, web));
        assertEquals(api.get(1), strategy.choose(API, api));
    }

    @Test
    void shouldRefuseAnEmptyCandidateList() {
        assertThrows(IllegalArgumentException.class, () -> strategy.choose(WEB, List.of()));
    }

    @Test
    void shouldStayInsideTheListWhenTheCounterWraps() {

        List<Backend> backends = backends(3);

        strategy.startAt(WEB, Long.MAX_VALUE - 2);

        for (int i = 0; i < 10; i++) {
            assertTrue(backends.contains(strategy.choose(WEB, backends)));
        }
    }

    @Test
    void shouldStayInsideTheListWhenMembersChange() {

        List<Backend> three = backends(3);

        strategy.choose(WEB, three);
        strategy.choose(WEB, three);

        List<Backend> two = List.of(three.get(0), three.get(2));

        for (int i = 0; i < 4; i++) {
            assertTrue(two.contains(strategy.choose(WEB, two)));
        }

        List<Backend> four = new ArrayList<>(three);
        four.add(backend(3));

        Map<Backend, Integer> counts = new HashMap<>();
        for (int i = 0; i < 8; i++) {
            counts.merge(strategy.choose(WEB, four), 1, Integer::sum);
        }

        four.forEach(backend -> assertEquals(2, counts.get(backend)));
    }

    @Test
    void shouldForgetRoutesThatAreNoLongerKnown() {

        strategy.choose(WEB, backends(2));
        strategy.choose(API, backends(2));

        strategy.retainRoutes(Set.of(API));

        assertEquals(1, strategy.trackedRoutes());
    }

    @Test
    void shouldShareRequestsEvenlyBetweenConcurrentCallers() throws Exception {

        List<Backend> backends = backends(2);
        int threads = 8;
        int perThread = 5_000;
        Map<Backend, AtomicInteger> counts = new ConcurrentHashMap<>();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<?>> futures = new ArrayList<>();

            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        counts.computeIfAbsent(strategy.choose(WEB, backends), key -> new AtomicInteger())
                                .incrementAndGet();
                    }
                    return null;
                }));
            }

            start.countDown();

            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(threads * perThread / 2, counts.get(backends.get(0)).get());
        assertEquals(threads * perThread / 2, counts.get(backends.get(1)).get());
    }

    private static List<Backend> backends(int count) {

        List<Backend> backends = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            backends.add(backend(i));
        }

        return backends;
    }

    private static Backend backend(int index) {
        return new Backend(UUID.randomUUID(), 18081 + index, T0.plusSeconds(index));
    }
}
