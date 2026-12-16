package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.route.RouteKey;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Chooses the backend of a request from the current route table.
 *
 * <p>A selection reads the route table once, so it never mixes the
 * backends of two tables. Of the backends of the route, only the
 * eligible ones are offered to the strategy. A route without any
 * backend is unknown; a route whose backends are all ineligible has
 * no healthy backend.
 */
public final class LoadBalancer implements BackendSelector {

    private final BackendRegistry registry;
    private final BackendEligibility eligibility;
    private final BalancingStrategy strategy;
    private final AtomicReference<RouteTable> seen = new AtomicReference<>();

    public LoadBalancer(
            BackendRegistry registry,
            BackendEligibility eligibility,
            BalancingStrategy strategy
    ) {
        this.registry = Objects.requireNonNull(registry, "Backend registry is required");
        this.eligibility = Objects.requireNonNull(eligibility, "Backend eligibility is required");
        this.strategy = Objects.requireNonNull(strategy, "Balancing strategy is required");
    }

    @Override
    public Selection select(RouteKey route) {

        RouteTable table = registry.current();

        forgetRemovedRoutes(table);

        List<Backend> backends = table.backends(route);

        if (backends.isEmpty()) {
            return Selection.UNKNOWN_ROUTE;
        }

        List<Backend> candidates = backends.stream()
                .filter(eligibility::isEligible)
                .toList();

        if (candidates.isEmpty()) {
            return Selection.NO_HEALTHY_BACKEND;
        }

        return new Selected(strategy.choose(route, candidates));
    }

    private void forgetRemovedRoutes(RouteTable table) {

        RouteTable previous = seen.get();

        if (previous != table
                && (previous == null || !table.generatedAt().isBefore(previous.generatedAt()))
                && seen.compareAndSet(previous, table)) {
            strategy.retainRoutes(table.routes().keySet());
        }
    }
}
