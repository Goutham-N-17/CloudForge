package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.Principal;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Passes an authenticated request to the first resource that
 * answers it.
 */
public final class BrokerApi implements ApiDispatcher {

    private final List<ApiDispatcher> resources;

    public BrokerApi(List<ApiDispatcher> resources) {
        this.resources = List.copyOf(Objects.requireNonNull(resources, "Resources are required"));
    }

    @Override
    public boolean dispatch(HttpExchange exchange, Principal principal, List<String> segments) throws IOException {

        for (ApiDispatcher resource : resources) {
            if (resource.dispatch(exchange, principal, segments)) {
                return true;
            }
        }

        return false;
    }
}
