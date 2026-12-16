package com.cloudforge.gateway.backend;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.cloudforge.gateway.backend.RouteTableTest.T0;
import static com.cloudforge.gateway.backend.RouteTableTest.WEB;
import static com.cloudforge.gateway.backend.RouteTableTest.backend;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackendRegistryTest {

    private final Backend one = backend("00000000-0000-0000-0000-000000000001", 18081, 0);

    @Test
    void shouldStartWithoutRoutes() {
        assertSame(RouteTable.EMPTY, new BackendRegistry().current());
    }

    @Test
    void shouldReplaceTheTableAsAWhole() {

        BackendRegistry registry = new BackendRegistry();
        RouteTable first = new RouteTable(T0, Map.of(WEB, List.of(one)));
        RouteTable removed = new RouteTable(T0.plusSeconds(2), Map.of());

        assertTrue(registry.replace(first));
        assertSame(first, registry.current());

        assertTrue(registry.replace(removed));
        assertTrue(registry.current().backends(WEB).isEmpty());
    }

    @Test
    void shouldNotBringBackABackendWithAnOlderAnswer() {

        BackendRegistry registry = new BackendRegistry();
        RouteTable withBackend = new RouteTable(T0, Map.of(WEB, List.of(one)));
        RouteTable withoutBackend = new RouteTable(T0.plusSeconds(2), Map.of());

        registry.replace(withoutBackend);

        assertFalse(registry.replace(withBackend));
        assertTrue(registry.current().backends(WEB).isEmpty());
    }

    @Test
    void shouldAcceptAnAnswerWithTheSameGenerationTime() {

        BackendRegistry registry = new BackendRegistry();
        RouteTable first = new RouteTable(T0, Map.of());
        RouteTable second = new RouteTable(T0, Map.of(WEB, List.of(one)));

        registry.replace(first);

        assertTrue(registry.replace(second));
        assertSame(second, registry.current());
    }
}
