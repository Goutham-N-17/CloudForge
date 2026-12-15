package com.cloudforge.gateway.proxy;

import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.route.RoutedRequest;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.Objects;

/**
 * Forwards a routed request to the backend that the selector chooses.
 */
public final class ProxyDispatcher implements RouteDispatcher {

    private final BackendSelector selector;
    private final ReverseProxy proxy;
    private final ErrorResponses errors;

    public ProxyDispatcher(BackendSelector selector, ReverseProxy proxy, ErrorResponses errors) {
        this.selector = Objects.requireNonNull(selector, "Backend selector is required");
        this.proxy = Objects.requireNonNull(proxy, "Reverse proxy is required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
    }

    @Override
    public boolean dispatch(HttpExchange exchange, RoutedRequest request) throws IOException {

        return switch (selector.select(request.route())) {
            case BackendSelector.UnknownRoute unknown -> false;
            case BackendSelector.NoHealthyBackend none -> {
                errors.send(exchange, GatewayError.NO_HEALTHY_BACKEND);
                yield true;
            }
            case BackendSelector.Selected selected -> {
                proxy.forward(exchange, request, selected.backend());
                yield true;
            }
        };
    }
}
