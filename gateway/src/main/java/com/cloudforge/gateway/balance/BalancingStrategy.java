package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.route.RouteKey;

import java.util.List;
import java.util.Set;

/**
 * Chooses one backend among the backends of a route that may
 * receive traffic.
 */
public interface BalancingStrategy {

    /**
     * Chooses a backend.
     *
     * @param route      the route of the request
     * @param candidates the eligible backends of the route, never empty,
     *                   in the order of the route table
     */
    Backend choose(RouteKey route, List<Backend> candidates);

    /**
     * Drops any state kept for routes that are no longer known. The
     * default keeps no state.
     */
    default void retainRoutes(Set<RouteKey> routes) {
    }
}
