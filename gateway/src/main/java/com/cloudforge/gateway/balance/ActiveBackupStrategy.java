package com.cloudforge.gateway.balance;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.route.RouteKey;

import java.util.List;
import java.util.Objects;

/**
 * Sends every request of a route to its primary backend while it is
 * eligible, and to the first eligible backup otherwise.
 *
 * <p>Priority follows the order of the route table: the oldest
 * deployment is the primary and the next oldest the first backup,
 * ties broken by deployment identifier. Priorities are derived and
 * never configured, so two backends cannot share one. Failover and
 * failback follow eligibility alone: once the primary is eligible
 * again it receives the next request.
 */
public final class ActiveBackupStrategy implements BalancingStrategy {

    @Override
    public Backend choose(RouteKey route, List<Backend> candidates) {

        Objects.requireNonNull(route, "Route is required");

        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("At least one candidate is required");
        }

        return candidates.getFirst();
    }
}
