package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.route.RouteKey;

import java.util.List;
import java.util.Objects;

/**
 * Chooses the backend of a request from the current route table.
 */
public final class LoadBalancer implements BackendSelector {

    private final BackendRegistry registry;

    public LoadBalancer(BackendRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "Backend registry is required");
    }

    @Override
    public Selection select(RouteKey route) {

        List<Backend> backends = registry.current().backends(route);

        if (backends.isEmpty()) {
            return Selection.UNKNOWN_ROUTE;
        }

        return new Selected(backends.getFirst());
    }
}
