package com.cloudforge.gateway.backend;

import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteTableTest {

    static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");

    static final RouteKey WEB = new RouteKey("demo", "web");

    static Backend backend(String id, int port, int secondsAfterT0) {
        return new Backend(UUID.fromString(id), port, T0.plusSeconds(secondsAfterT0));
    }

    @Test
    void shouldOrderBackendsOldestFirstThenByIdentifier() {

        Backend young = backend("00000000-0000-0000-0000-000000000001", 18081, 20);
        Backend oldB = backend("00000000-0000-0000-0000-00000000000b", 18082, 10);
        Backend oldA = backend("00000000-0000-0000-0000-00000000000a", 18083, 10);

        RouteTable table = new RouteTable(T0, Map.of(WEB, List.of(young, oldB, oldA)));

        assertEquals(List.of(oldA, oldB, young), table.backends(WEB));
        assertEquals(3, table.backendCount());
    }

    @Test
    void shouldAnswerAnEmptyListForAnUnknownRoute() {
        assertTrue(RouteTable.EMPTY.backends(WEB).isEmpty());
        assertEquals(0, RouteTable.EMPTY.backendCount());
    }

    @Test
    void shouldNotChangeWhenTheGivenMapChanges() {

        Map<RouteKey, List<Backend>> routes = new java.util.HashMap<>();
        routes.put(WEB, List.of(backend("00000000-0000-0000-0000-000000000001", 18081, 0)));

        RouteTable table = new RouteTable(T0, routes);
        routes.clear();

        assertEquals(1, table.backends(WEB).size());
        assertThrows(UnsupportedOperationException.class, () -> table.routes().clear());
    }

    @Test
    void shouldRejectInvalidTables() {

        Backend one = backend("00000000-0000-0000-0000-000000000001", 18081, 0);

        assertThrows(IllegalArgumentException.class,
                () -> new RouteTable(T0, Map.of(WEB, List.of())));
        assertThrows(IllegalArgumentException.class,
                () -> new RouteTable(T0, Map.of(WEB, List.of(one, new Backend(one.deploymentId(), 18082, T0)))));
        assertThrows(NullPointerException.class, () -> new RouteTable(null, Map.of()));
    }

    @Test
    void shouldCompareRoutesWithoutTheGenerationTime() {

        Backend one = backend("00000000-0000-0000-0000-000000000001", 18081, 0);

        RouteTable first = new RouteTable(T0, Map.of(WEB, List.of(one)));
        RouteTable later = new RouteTable(T0.plusSeconds(5), Map.of(WEB, List.of(one)));
        RouteTable other = new RouteTable(T0.plusSeconds(5), Map.of());

        assertTrue(first.sameRoutes(later));
        assertFalse(first.sameRoutes(other));
    }
}
