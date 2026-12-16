package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class LoadBalancerTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey WEB = new RouteKey("demo", "web");

    @Test
    void shouldAnswerUnknownRouteWithoutBackends() {
        assertSame(BackendSelector.Selection.UNKNOWN_ROUTE,
                new LoadBalancer(new BackendRegistry()).select(WEB));
    }

    @Test
    void shouldSelectFromTheCurrentTable() {

        Backend backend = new Backend(UUID.randomUUID(), 18081, T0);
        BackendRegistry registry = new BackendRegistry();
        LoadBalancer balancer = new LoadBalancer(registry);

        registry.replace(new RouteTable(T0, Map.of(WEB, List.of(backend))));

        assertEquals(new BackendSelector.Selected(backend), balancer.select(WEB));

        registry.replace(new RouteTable(T0.plusSeconds(1), Map.of()));

        assertSame(BackendSelector.Selection.UNKNOWN_ROUTE, balancer.select(WEB));
    }
}
