package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.route.RouteKey;

import java.util.Objects;

/**
 * The scope of one budget: one client of one route.
 *
 * @param client the address of the client, as the gateway resolved it
 */
public record RateKey(RouteKey route, String client) {

    public RateKey {
        Objects.requireNonNull(route, "Route is required");
        Objects.requireNonNull(client, "Client is required");
    }
}
