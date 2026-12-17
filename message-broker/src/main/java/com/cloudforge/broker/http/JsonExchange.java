package com.cloudforge.broker.http;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads JSON request bodies and writes JSON answers.
 *
 * <p>A request body must be declared as application/json, optionally
 * with charset=utf-8, must not exceed the limit of its resource and
 * must be one JSON object without repeated keys or trailing text.
 */
public final class JsonExchange {

    static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final ErrorResponses errors;

    public JsonExchange(ErrorResponses errors) {
        this.errors = errors;
    }

    /**
     * The JSON object of the request body, or none after an error
     * answer was sent.
     */
    public Optional<JsonNode> readObject(HttpExchange exchange, int maxBytes) throws IOException {

        if (!isJson(exchange.getRequestHeaders().get("Content-Type"))) {
            errors.send(exchange, BrokerError.UNSUPPORTED_MEDIA_TYPE);
            return Optional.empty();
        }

        String declared = exchange.getRequestHeaders().getFirst("Content-Length");

        if (declared != null && isLargerThan(declared, maxBytes)) {
            errors.send(exchange, BrokerError.PAYLOAD_TOO_LARGE);
            return Optional.empty();
        }

        byte[] body;

        try (InputStream input = exchange.getRequestBody()) {
            body = input.readNBytes(maxBytes + 1);
        }

        if (body.length > maxBytes) {
            errors.send(exchange, BrokerError.PAYLOAD_TOO_LARGE);
            return Optional.empty();
        }

        JsonNode node;

        try {
            node = JSON.readTree(body);
        } catch (IOException exception) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return Optional.empty();
        }

        if (node == null || !node.isObject()) {
            errors.send(exchange, BrokerError.INVALID_REQUEST);
            return Optional.empty();
        }

        return Optional.of(node);
    }

    /** Sends a JSON answer that no cache keeps. */
    public static void send(HttpExchange exchange, int status, Object body, Map<String, String> extraHeaders)
            throws IOException {

        byte[] content = JSON.writeValueAsBytes(body);

        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json");
        headers.set("Cache-Control", "no-store");
        extraHeaders.forEach(headers::set);

        exchange.sendResponseHeaders(status, content.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(content);
        }
    }

    /** Whether there is exactly one Content-Type of application/json, with charset=utf-8 at most. */
    static boolean isJson(List<String> contentTypes) {

        if (contentTypes == null || contentTypes.size() != 1) {
            return false;
        }

        String[] parts = contentTypes.get(0).split(";", -1);

        if (!"application/json".equals(parts[0].trim().toLowerCase(Locale.ROOT))) {
            return false;
        }

        if (parts.length == 1) {
            return true;
        }

        if (parts.length != 2) {
            return false;
        }

        String parameter = parts[1].trim().toLowerCase(Locale.ROOT).replace("\"", "");

        return "charset=utf-8".equals(parameter);
    }

    private static boolean isLargerThan(String declared, int maxBytes) {

        String value = declared.trim();

        if (value.isEmpty() || value.length() > 18 || !value.chars().allMatch(Character::isDigit)) {
            // The server rejects a malformed length before the handler runs.
            return false;
        }

        return Long.parseLong(value) > maxBytes;
    }
}
