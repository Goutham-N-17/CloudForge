package com.cloudforge.gateway.proxy;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.route.RouteKey;

import java.util.Objects;

/**
 * Chooses the backend that receives a request of a route.
 */
@FunctionalInterface
public interface BackendSelector {

    /** A selector without routes. */
    BackendSelector NONE = route -> Selection.UNKNOWN_ROUTE;

    Selection select(RouteKey route);

    sealed interface Selection permits UnknownRoute, NoHealthyBackend, Selected {

        Selection UNKNOWN_ROUTE = new UnknownRoute();

        Selection NO_HEALTHY_BACKEND = new NoHealthyBackend();
    }

    /** No application with this name has a running workload. */
    record UnknownRoute() implements Selection {
    }

    /** The route exists, but none of its backends may receive traffic. */
    record NoHealthyBackend() implements Selection {
    }

    record Selected(Backend backend) implements Selection {

        public Selected {
            Objects.requireNonNull(backend, "Backend is required");
        }
    }
}
