package com.cloudforge.gateway.backend;

import com.cloudforge.gateway.route.RouteKey;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * An immutable set of routes and their backends, as one answer of
 * the Control Plane described them.
 *
 * <p>The backends of a route are ordered oldest deployment first,
 * ties broken by deployment identifier.
 */
public final class RouteTable {

    public static final RouteTable EMPTY = new RouteTable(Instant.EPOCH, Map.of());

    private final Instant generatedAt;
    private final Map<RouteKey, List<Backend>> routes;

    public RouteTable(Instant generatedAt, Map<RouteKey, List<Backend>> routes) {

        this.generatedAt = Objects.requireNonNull(generatedAt, "Generation time is required");
        Objects.requireNonNull(routes, "Routes are required");

        Map<RouteKey, List<Backend>> copy = new TreeMap<>();

        routes.forEach((route, backends) -> {
            Objects.requireNonNull(route, "Route is required");
            if (backends.isEmpty()) {
                throw new IllegalArgumentException("A route needs at least one backend");
            }
            List<Backend> ordered = backends.stream()
                    .sorted(Backend.OLDEST_FIRST)
                    .toList();
            if (ordered.stream().map(Backend::deploymentId).distinct().count() != ordered.size()) {
                throw new IllegalArgumentException("A deployment appears twice in a route");
            }
            copy.put(route, ordered);
        });

        this.routes = Collections.unmodifiableMap(copy);
    }

    public Instant generatedAt() {
        return generatedAt;
    }

    /** The backends of a route, oldest first, or an empty list. */
    public List<Backend> backends(RouteKey route) {
        return routes.getOrDefault(route, List.of());
    }

    public Map<RouteKey, List<Backend>> routes() {
        return routes;
    }

    public int backendCount() {
        return routes.values().stream().mapToInt(List::size).sum();
    }

    /** Whether both tables have the same routes and backends. */
    public boolean sameRoutes(RouteTable other) {
        return routes.equals(other.routes);
    }
}
