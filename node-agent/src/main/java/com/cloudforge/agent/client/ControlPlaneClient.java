
package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Objects;

public final class ControlPlaneClient {

    private final AgentConfig config;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public ControlPlaneClient(
            AgentConfig config,
            ObjectMapper objectMapper
    ) {

        this.config = Objects.requireNonNull(config);
        this.objectMapper = Objects.requireNonNull(objectMapper);

        this.httpClient = HttpClient.newBuilder()

                .connectTimeout(config.connectTimeout())

                .followRedirects(
                        HttpClient.Redirect.NEVER
                )

                .build();
    }

    public boolean checkHealth()
            throws IOException, InterruptedException {

        HttpRequest request = HttpRequest.newBuilder()

                .uri(
                        config.controlPlaneUrl()
                                .resolve("/api/v1/health")
                )

                .timeout(config.requestTimeout())

                .header("Accept", "application/json")

                .GET()

                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new IOException(
                    "Health check failed with HTTP status "
                            + response.statusCode()
            );
        }

        JsonNode body;

        try {
            body = objectMapper.readTree(response.body());
        } catch (IOException exception) {
            throw new IOException(
                    "Invalid health response JSON"
            );
        }

        return body != null
                && body.isObject()
                && "UP".equals(
                        body.path("status").asText()
                );
    }
}
