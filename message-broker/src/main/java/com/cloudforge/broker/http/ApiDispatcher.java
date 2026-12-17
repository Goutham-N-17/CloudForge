package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.List;

/**
 * Handles an authenticated request below /api/v1.
 */
@FunctionalInterface
public interface ApiDispatcher {

    /** A dispatcher that knows no resource. */
    ApiDispatcher NONE = (exchange, principal, segments) -> false;

    /**
     * Answers the request.
     *
     * @param segments the path segments after /api/v1, each checked
     *                 to contain only unreserved characters
     * @return false when no resource matches and nothing was sent
     */
    boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException;
}
