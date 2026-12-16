package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.route.RouteKey;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Hands the requests of a route to its eligible backends in turn.
 *
 * <p>Every route has its own counter. A request takes the next value
 * of the counter atomically and selects the candidate at that value
 * modulo the number of candidates, so concurrent requests never
 * select from a position outside the list. When the candidates of a
 * route change, the rotation continues from the current counter over
 * the new list; it is fair over a fixed set of backends only.
 */
public final class RoundRobinStrategy implements BalancingStrategy {

    private final ConcurrentMap<RouteKey, AtomicLong> counters = new ConcurrentHashMap<>();

    @Override
    public Backend choose(RouteKey route, List<Backend> candidates) {

        Objects.requireNonNull(route, "Route is required");

        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("At least one candidate is required");
        }

        if (candidates.size() == 1) {
            return candidates.getFirst();
        }

        long ticket = counters.computeIfAbsent(route, key -> new AtomicLong()).getAndIncrement();

        return candidates.get(Math.floorMod(ticket, candidates.size()));
    }

    @Override
    public void retainRoutes(Set<RouteKey> routes) {
        counters.keySet().retainAll(routes);
    }

    /** Starts the counter of a route at a given value, to test wrap-around. */
    void startAt(RouteKey route, long value) {
        counters.put(route, new AtomicLong(value));
    }

    int trackedRoutes() {
        return counters.size();
    }
}
