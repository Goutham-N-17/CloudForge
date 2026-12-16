package com.cloudforge.gateway.backend;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Objects;

/**
 * Reads the routes from GET /api/v1/gateway/routes of the Control
 * Plane with the gateway token.
 *
 * <p>Redirects are not followed, so the token is sent to the
 * configured Control Plane only. Answers above 4 MiB are refused.
 */
public final class ControlPlaneRouteSource implements RouteSource, AutoCloseable {

    static final String ROUTES_PATH = "/api/v1/gateway/routes";

    static final int MAX_ANSWER_BYTES = 4 * 1024 * 1024;

    private final HttpClient client;
    private final URI routesUri;
    private final String token;
    private final Duration requestTimeout;

    public ControlPlaneRouteSource(
            URI controlPlaneUrl,
            String token,
            Duration connectTimeout,
            Duration requestTimeout
    ) {
        Objects.requireNonNull(controlPlaneUrl, "Control Plane URL is required");
        this.token = Objects.requireNonNull(token, "Gateway token is required");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "Request timeout is required");

        if (token.isEmpty()) {
            throw new IllegalArgumentException("Gateway token is required");
        }

        this.routesUri = controlPlaneUrl.resolve(ROUTES_PATH);
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(Objects.requireNonNull(connectTimeout, "Connect timeout is required"))
                .build();
    }

    @Override
    public RouteTable fetch() throws RouteFetchException, InterruptedException {

        HttpRequest request = HttpRequest.newBuilder(routesUri)
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();

        HttpResponse<InputStream> response;

        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException exception) {
            throw new RouteFetchException("The Control Plane did not answer in time");
        } catch (IOException exception) {
            throw new RouteFetchException("The Control Plane could not be reached");
        }

        byte[] body;

        try (InputStream input = response.body()) {

            if (response.statusCode() == 401) {
                throw new RouteFetchException("The Control Plane refused the gateway token");
            }

            if (response.statusCode() != 200) {
                throw new RouteFetchException(
                        "The Control Plane answered with status " + response.statusCode());
            }

            body = input.readNBytes(MAX_ANSWER_BYTES + 1);

        } catch (IOException exception) {
            throw new RouteFetchException("The route answer could not be read");
        }

        if (body.length > MAX_ANSWER_BYTES) {
            throw new RouteFetchException("The route answer is too large");
        }

        return RouteSnapshotParser.parse(body);
    }

    @Override
    public void close() {
        client.close();
    }
}
