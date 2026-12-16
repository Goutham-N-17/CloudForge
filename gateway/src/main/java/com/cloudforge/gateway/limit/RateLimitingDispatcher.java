package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.route.RouteKey;
import com.cloudforge.gateway.route.RoutedRequest;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Charges each request of a known route to its client before it
 * reaches the next dispatcher.
 *
 * <p>An unknown route is answered 404 by the server without taking a
 * token. A request over its budget is answered 429 with Retry-After
 * and never reaches a backend. A request that passes keeps its token
 * whatever the backend later answers, failures included.
 */
public final class RateLimitingDispatcher implements RouteDispatcher {

    public static final String FORWARDED_FOR = "X-Forwarded-For";

    private final Predicate<RouteKey> knownRoute;
    private final RateLimitPolicies policies;
    private final RateLimiter limiter;
    private final ClientIdentity identity;
    private final ErrorResponses errors;
    private final RouteDispatcher next;

    public RateLimitingDispatcher(
            Predicate<RouteKey> knownRoute,
            RateLimitPolicies policies,
            RateLimiter limiter,
            ClientIdentity identity,
            ErrorResponses errors,
            RouteDispatcher next
    ) {
        this.knownRoute = Objects.requireNonNull(knownRoute, "Route lookup is required");
        this.policies = Objects.requireNonNull(policies, "Rate limit policies are required");
        this.limiter = Objects.requireNonNull(limiter, "Rate limiter is required");
        this.identity = Objects.requireNonNull(identity, "Client identity is required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
        this.next = Objects.requireNonNull(next, "Next dispatcher is required");
    }

    @Override
    public boolean dispatch(HttpExchange exchange, RoutedRequest request) throws IOException {

        if (!knownRoute.test(request.route())) {
            return false;
        }

        Optional<RateLimitPolicy> policy = policies.forRoute(request.route());

        if (policy.isPresent()) {

            List<String> forwardedFor = exchange.getRequestHeaders().get(FORWARDED_FOR);
            String client = identity.resolve(exchange.getRemoteAddress(),
                    forwardedFor == null ? List.of() : forwardedFor);
            RateDecision decision = limiter.acquire(new RateKey(request.route(), client), policy.get());

            if (!decision.allowed()) {
                errors.send(exchange, GatewayError.RATE_LIMITED,
                        Map.of("Retry-After", Long.toString(decision.retryAfterSeconds())));
                return true;
            }
        }

        return next.dispatch(exchange, request);
    }
}
