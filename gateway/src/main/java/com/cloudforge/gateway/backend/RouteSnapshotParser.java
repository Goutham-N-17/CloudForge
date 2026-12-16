package com.cloudforge.gateway.backend;

import com.cloudforge.gateway.route.RouteKey;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads the answer of GET /api/v1/gateway/routes.
 *
 * <p>The whole answer is refused when any part is invalid, so a
 * damaged answer never replaces the routes in use. Unknown fields
 * are ignored.
 */
public final class RouteSnapshotParser {

    private static final ObjectMapper JSON = new ObjectMapper();

    private RouteSnapshotParser() {
    }

    public static RouteTable parse(byte[] body) throws RouteFetchException {

        JsonNode root;

        try {
            root = JSON.readTree(body);
        } catch (IOException exception) {
            throw new RouteFetchException("The route answer is not valid JSON");
        }

        if (root == null || !root.isObject()) {
            throw new RouteFetchException("The route answer is not a JSON object");
        }

        try {
            Instant generatedAt = Instant.parse(text(root, "generatedAt"));
            Map<RouteKey, List<Backend>> routes = new LinkedHashMap<>();

            for (JsonNode route : array(root, "routes")) {

                RouteKey key = new RouteKey(text(route, "project"), text(route, "application"));
                List<Backend> backends = new ArrayList<>();

                for (JsonNode backend : array(route, "backends")) {
                    backends.add(new Backend(
                            UUID.fromString(text(backend, "deploymentId")),
                            port(backend),
                            Instant.parse(text(backend, "createdAt"))));
                }

                if (routes.putIfAbsent(key, backends) != null) {
                    throw new IllegalArgumentException("A route appears twice");
                }
            }

            return new RouteTable(generatedAt, routes);

        } catch (IllegalArgumentException | DateTimeParseException | NullPointerException exception) {
            throw new RouteFetchException("The route answer contains an invalid route");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Missing text field");
        }
        return value.asText();
    }

    private static JsonNode array(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isArray()) {
            throw new IllegalArgumentException("Missing array field");
        }
        return value;
    }

    private static int port(JsonNode backend) {
        JsonNode value = backend.get("hostPort");
        if (value == null || !value.isInt()) {
            throw new IllegalArgumentException("Missing host port");
        }
        return value.intValue();
    }
}
