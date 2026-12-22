package com.cloudforge.gateway.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Writes gateway error responses in the error format of the
 * Control Plane, without the request path.
 */
public final class ErrorResponses {

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final Clock clock;

    private final Consumer<GatewayError> sent;

    public ErrorResponses(Clock clock) {
        this(clock, error -> { });
    }

    /**
     * @param sent told of every error before it is written, also when
     *             the client is gone
     */
    public ErrorResponses(Clock clock, Consumer<GatewayError> sent) {
        this.clock = Objects.requireNonNull(clock, "Clock is required");
        this.sent = Objects.requireNonNull(sent, "Error listener is required");
    }

    public void send(HttpExchange exchange, GatewayError error) throws IOException {
        send(exchange, error, Map.of());
    }

    public void send(
            HttpExchange exchange,
            GatewayError error,
            Map<String, String> extraHeaders
    ) throws IOException {

        sent.accept(error);

        byte[] body = body(error, clock.instant());

        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json");
        headers.set("Cache-Control", "no-store");
        extraHeaders.forEach(headers::set);

        if ("HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(error.status(), -1);
            return;
        }

        exchange.sendResponseHeaders(error.status(), body.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    static byte[] body(GatewayError error, Instant timestamp) {

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("timestamp", timestamp);
        fields.put("status", error.status());
        fields.put("code", error.name());
        fields.put("message", error.message());

        try {
            return JSON.writeValueAsBytes(fields);
        } catch (IOException exception) {
            throw new IllegalStateException("Error response could not be written", exception);
        }
    }
}
