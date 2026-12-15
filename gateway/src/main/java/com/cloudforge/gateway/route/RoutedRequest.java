package com.cloudforge.gateway.route;

import java.util.Objects;

/**
 * A request for a route, with the path and query that the
 * backend receives.
 *
 * @param route        the application route
 * @param upstreamPath raw path after the route prefix, starting with a slash
 * @param rawQuery     raw query without the question mark, or null
 */
public record RoutedRequest(RouteKey route, String upstreamPath, String rawQuery) {

    public RoutedRequest {

        Objects.requireNonNull(route, "Route is required");
        Objects.requireNonNull(upstreamPath, "Upstream path is required");

        if (!upstreamPath.startsWith("/")) {
            throw new IllegalArgumentException("Upstream path must start with a slash");
        }
    }

    /**
     * The request target sent to the backend: raw path and raw query
     * exactly as the client sent them after the route prefix.
     */
    public String upstreamTarget() {
        return rawQuery == null ? upstreamPath : upstreamPath + "?" + rawQuery;
    }
}
