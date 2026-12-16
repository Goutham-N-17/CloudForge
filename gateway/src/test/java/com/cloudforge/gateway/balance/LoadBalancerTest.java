package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadBalancerTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final RouteKey API = new RouteKey("demo", "api");

    private final BackendRegistry registry = new BackendRegistry();

    @Test
    void shouldAnswerUnknownRouteWithoutBackends() {
        assertSame(BackendSelector.Selection.UNKNOWN_ROUTE, roundRobin(BackendEligibility.ALL).select(WEB));
    }

    @Test
    void shouldRotateBetweenTheBackendsOfTheCurrentTable() {

        Backend first = backend(0);
        Backend second = backend(1);
        LoadBalancer balancer = roundRobin(BackendEligibility.ALL);

        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(second, first))));

        assertEquals(new BackendSelector.Selected(first), balancer.select(WEB));
        assertEquals(new BackendSelector.Selected(second), balancer.select(WEB));
        assertEquals(new BackendSelector.Selected(first), balancer.select(WEB));

        registry.replace(new RouteTable(T0.plusSeconds(1), Map.of()));

        assertSame(BackendSelector.Selection.UNKNOWN_ROUTE, balancer.select(WEB));
    }

    @Test
    void shouldOfferOnlyEligibleBackends() {

        Backend first = backend(0);
        Backend second = backend(1);
        Backend third = backend(2);
        LoadBalancer balancer = roundRobin(backend -> !backend.equals(second));

        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(first, second, third))));

        for (int i = 0; i < 6; i++) {
            Backend chosen = ((BackendSelector.Selected) balancer.select(WEB)).backend();
            assertEquals(i % 2 == 0 ? first : third, chosen);
        }
    }

    @Test
    void shouldAnswerNoHealthyBackendWhenNoBackendIsEligible() {

        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(backend(0), backend(1)))));

        assertSame(BackendSelector.Selection.NO_HEALTHY_BACKEND, roundRobin(backend -> false).select(WEB));
    }

    @Test
    void shouldForgetTheRotationOfRemovedRoutes() {

        RoundRobinStrategy strategy = new RoundRobinStrategy();
        LoadBalancer balancer = new LoadBalancer(registry, BackendEligibility.ALL, strategy);

        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(backend(0), backend(1)),
                API, List.of(backend(2), backend(3)))));

        balancer.select(WEB);
        balancer.select(API);

        assertEquals(2, strategy.trackedRoutes());

        registry.replace(new RouteTable(T0.plusSeconds(1), Map.of(API, List.of(backend(2), backend(3)))));

        balancer.select(API);

        assertEquals(1, strategy.trackedRoutes());
    }

    @Test
    void shouldNeverSelectABackendOutsideTheTableWhileTablesChange() throws Exception {

        List<Backend> pool = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            pool.add(backend(i));
        }

        Set<Backend> known = Set.copyOf(pool);
        Set<Backend> chosen = ConcurrentHashMap.newKeySet();
        LoadBalancer balancer = roundRobin(BackendEligibility.ALL);
        AtomicBoolean running = new AtomicBoolean(true);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(5);

        registry.replace(new RouteTable(T0, Map.of(WEB, pool)));

        try {
            List<Future<?>> selectors = new ArrayList<>();

            for (int t = 0; t < 4; t++) {
                selectors.add(threads.submit(() -> {
                    start.await();
                    while (running.get()) {
                        if (balancer.select(WEB) instanceof BackendSelector.Selected selected) {
                            chosen.add(selected.backend());
                        }
                    }
                    return null;
                }));
            }

            Future<?> updater = threads.submit(() -> {
                start.await();
                for (int i = 1; i <= 2_000; i++) {
                    registry.replace(new RouteTable(T0.plusMillis(i),
                            Map.of(WEB, pool.subList(0, 1 + i % pool.size()))));
                }
                return null;
            });

            start.countDown();
            updater.get(30, TimeUnit.SECONDS);
            running.set(false);

            for (Future<?> selector : selectors) {
                selector.get(30, TimeUnit.SECONDS);
            }
        } finally {
            threads.shutdownNow();
        }

        assertTrue(known.containsAll(chosen));
        assertTrue(chosen.contains(pool.getFirst()));
    }

    @Test
    void shouldRequireItsCollaborators() {

        assertThrows(NullPointerException.class,
                () -> new LoadBalancer(null, BackendEligibility.ALL, new RoundRobinStrategy()));
        assertThrows(NullPointerException.class,
                () -> new LoadBalancer(registry, null, new RoundRobinStrategy()));
        assertThrows(NullPointerException.class,
                () -> new LoadBalancer(registry, BackendEligibility.ALL, null));
    }

    private LoadBalancer roundRobin(BackendEligibility eligibility) {
        return new LoadBalancer(registry, eligibility, new RoundRobinStrategy());
    }

    private static Backend backend(int index) {
        return new Backend(UUID.randomUUID(), 18081 + index, T0.plusSeconds(index));
    }
}
