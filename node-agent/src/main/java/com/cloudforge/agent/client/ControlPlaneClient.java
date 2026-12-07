package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.json.RegistrationResponseReader;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class ControlPlaneClient {

    private static final String HEALTH_ENDPOINT =
            "/api/v1/health";

    private static final String REGISTRATION_ENDPOINT =
            "/api/v1/agents/register";

    private static final int MAXIMUM_HEALTH_RESPONSE_BYTES =
            16 * 1024;

    private static final int MAXIMUM_REGISTRATION_RESPONSE_BYTES =
            16 * 1024;

    private static final Pattern JSON_CONTENT_TYPE =
            Pattern.compile(
                    "application/json"
                            + "(?:[ \\t]*;[ \\t]*charset[ \\t]*="
                            + "[ \\t]*(?:utf-8|\"utf-8\"))?",
                    Pattern.CASE_INSENSITIVE
            );

    private final AgentConfig config;

    private final ObjectMapper objectMapper;

    private final BoundedHttpExecutor httpExecutor;

    private final RegistrationResponseReader registrationResponseReader;

    // Constructor

    public ControlPlaneClient(
            AgentConfig config,
            ObjectMapper objectMapper
    ) {

        this.config = Objects.requireNonNull(config);

        this.objectMapper = Objects.requireNonNull(objectMapper);

        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(config.connectTimeout())
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .build();

        this.httpExecutor =
                new BoundedHttpExecutor(httpClient);

        this.registrationResponseReader =
                new RegistrationResponseReader();
    }

    // Existing health-check functionality

    public boolean checkHealth()
            throws IOException, InterruptedException {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(
                                config.controlPlaneUrl()
                                        .resolve(HEALTH_ENDPOINT)
                        )
                        .timeout(config.requestTimeout())
                        .header("Accept", "application/json")
                        .GET()
                        .build();

        HttpResponse<byte[]> response =
                httpExecutor.execute(
                        request,
                        config.requestTimeout(),
                        MAXIMUM_HEALTH_RESPONSE_BYTES
                );

        if (response.statusCode() != 200) {

            throw new IOException(
                    "Health check failed with HTTP status "
                            + response.statusCode()
            );
        }

        String responseBody =
                StrictUtf8Decoder.decode(response.body());

        JsonNode body;

        try {

            body = objectMapper.readTree(responseBody);

        } catch (IOException exception) {

            throw new IOException(
                    "Invalid health response JSON"
            );
        }

        return body != null
                && body.isObject()
                && "UP".equals(body.path("status").asText());
    }

    // Node registration

    public AgentRegistrationResponse register(
            AgentRegistrationRequest registrationRequest
    ) throws RegistrationException, InterruptedException {

        HttpRequest request =
                prepareRegistrationRequest(registrationRequest);

        HttpResponse<byte[]> response;

        try {

            response = httpExecutor.execute(
                    request,
                    config.requestTimeout(),
                    MAXIMUM_REGISTRATION_RESPONSE_BYTES
            );

        } catch (IOException exception) {

            throw RegistrationFailureClassifier
                    .transportFailure(exception);
        }

        RegistrationFailureClassifier.requireCreated(
                response.statusCode()
        );

        if (!hasSupportedJsonContentType(response.headers())) {

            throw RegistrationFailureClassifier
                    .invalidContentType();
        }

        AgentRegistrationResponse registrationResponse;

        try {

            String responseBody =
                    StrictUtf8Decoder.decode(response.body());

            registrationResponse =
                    registrationResponseReader.read(responseBody);

        } catch (IOException exception) {

            throw RegistrationFailureClassifier
                    .invalidResponse();
        }

        if (!registrationRequest.nodeName().equals(
                registrationResponse.nodeName()
        )) {

            throw RegistrationFailureClassifier
                    .nodeNameMismatch();
        }

        return registrationResponse;
    }

    // Local request preparation

    private HttpRequest prepareRegistrationRequest(
            AgentRegistrationRequest registrationRequest
    ) throws RegistrationException {

        if (registrationRequest == null) {

            throw RegistrationFailureClassifier
                    .requestPreparationFailed();
        }

        try {

            String requestBody =
                    objectMapper.writeValueAsString(
                            registrationRequest
                    );

            return HttpRequest.newBuilder()
                    .uri(
                            config.controlPlaneUrl()
                                    .resolve(REGISTRATION_ENDPOINT)
                    )
                    .timeout(config.requestTimeout())
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(
                            HttpRequest.BodyPublishers.ofString(
                                    requestBody,
                                    StandardCharsets.UTF_8
                            )
                    )
                    .build();

        } catch (IOException | RuntimeException exception) {

            throw RegistrationFailureClassifier
                    .requestPreparationFailed();
        }
    }

    // Registration response media-type validation

    private static boolean hasSupportedJsonContentType(
            HttpHeaders headers
    ) {

        List<String> values =
                headers.allValues("Content-Type");

        if (values.size() != 1) {
            return false;
        }

        return JSON_CONTENT_TYPE
                .matcher(values.getFirst().strip())
                .matches();
    }
}