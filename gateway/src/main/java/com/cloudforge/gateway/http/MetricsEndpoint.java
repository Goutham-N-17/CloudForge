package com.cloudforge.gateway.http;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.regex.Pattern;

/**
 * The metrics of the gateway, only for a client that presents the
 * monitoring token as a bearer token.
 *
 * <p>Only the SHA-256 of the token is configured. Without it every
 * request is refused. The answer never names the reason of a refusal.
 */
public final class MetricsEndpoint {

    public static final String PATH = "/gateway/metrics";

    /** SHA-256 of the monitoring token in hexadecimal, empty or absent to refuse all. */
    public static final String TOKEN_HASH = "CLOUDFORGE_MONITORING_TOKEN_HASH";

    static final String CONTENT_TYPE = "text/plain; version=0.0.4; charset=utf-8";

    static final int MAX_TOKEN_LENGTH = 512;

    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{64}");

    private static final Pattern TOKEN = Pattern.compile("[\\x21-\\x7e]{1," + MAX_TOKEN_LENGTH + "}");

    private static final String BEARER = "Bearer ";

    private final Optional<byte[]> expected;
    private final IntFunction<String> metrics;
    private final ErrorResponses errors;

    /**
     * @param metrics renders the metrics for the number of routed
     *                requests in flight
     */
    MetricsEndpoint(Optional<byte[]> expected, IntFunction<String> metrics, ErrorResponses errors) {
        this.expected = Objects.requireNonNull(expected, "Token hash is required, empty when absent");
        this.metrics = Objects.requireNonNull(metrics, "Metrics are required");
        this.errors = Objects.requireNonNull(errors, "Error responses are required");
    }

    /**
     * The endpoint for the token hash in the environment.
     *
     * @throws IllegalArgumentException if the hash is set but not 64
     *                                  hexadecimal characters; the
     *                                  message never contains it
     */
    public static MetricsEndpoint fromEnvironment(
            Map<String, String> environment,
            IntFunction<String> metrics,
            ErrorResponses errors
    ) {
        String hash = environment.getOrDefault(TOKEN_HASH, "");

        if (hash.isEmpty()) {
            return new MetricsEndpoint(Optional.empty(), metrics, errors);
        }
        if (!HEX.matcher(hash).matches()) {
            throw new IllegalArgumentException(TOKEN_HASH + " must have 64 hexadecimal characters");
        }

        return new MetricsEndpoint(Optional.of(HexFormat.of().parseHex(hash.toLowerCase(Locale.ROOT))), metrics, errors);
    }

    /** Whether a token hash is configured. */
    public boolean hasToken() {
        return expected.isPresent();
    }

    void handle(HttpExchange exchange, String method, int requestsInFlight) throws IOException {

        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            errors.send(exchange, GatewayError.METHOD_NOT_ALLOWED, Map.of("Allow", "GET, HEAD"));
            return;
        }

        if (!authorized(exchange.getRequestHeaders().get("Authorization"))) {
            errors.send(exchange, GatewayError.AUTHENTICATION_FAILED, Map.of("WWW-Authenticate", "Bearer"));
            return;
        }

        byte[] body = metrics.apply(requestsInFlight).getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set("Content-Type", CONTENT_TYPE);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");

        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            return;
        }

        exchange.sendResponseHeaders(200, body.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private boolean authorized(List<String> headers) {

        if (expected.isEmpty() || headers == null || headers.size() != 1) {
            return false;
        }

        String header = headers.get(0);

        if (!header.startsWith(BEARER)) {
            return false;
        }

        String token = header.substring(BEARER.length());

        // An empty expected digest never equals a computed one.
        return TOKEN.matcher(token).matches()
                && MessageDigest.isEqual(expected.get(), sha256(token));
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
