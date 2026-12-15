package com.cloudforge.gateway.http;

import com.cloudforge.gateway.route.RoutedRequest;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;

/**
 * Handles a request that names a route.
 */
@FunctionalInterface
public interface RouteDispatcher {

    /** A dispatcher that knows no route. */
    RouteDispatcher NONE = (exchange, request) -> false;

    /**
     * Answers the request.
     *
     * @return false when the route is unknown and nothing was sent
     */
    boolean dispatch(HttpExchange exchange, RoutedRequest request) throws IOException;
}
