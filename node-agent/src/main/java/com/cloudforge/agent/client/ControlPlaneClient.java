package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.json.RegistrationResponseReader;
import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.dto.AgentHeartbeatResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.heartbeat.HeartbeatException;
import com.cloudforge.agent.heartbeat.HeartbeatFailureReason;
import com.cloudforge.agent.json.HeartbeatResponseReader;

import java.net.http.HttpTimeoutException;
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

        private static final String HEALTH_ENDPOINT = "/api/v1/health";

        private static final String REGISTRATION_ENDPOINT = "/api/v1/agents/register";

        private static final int MAXIMUM_HEALTH_RESPONSE_BYTES = 16 * 1024;

        private static final int MAXIMUM_REGISTRATION_RESPONSE_BYTES = 16 * 1024;

        private static final int MAXIMUM_HEARTBEAT_RESPONSE_BYTES = 16 * 1024;

        private final HeartbeatResponseReader heartbeatResponseReader = new HeartbeatResponseReader();

        private static final Pattern JSON_CONTENT_TYPE = Pattern.compile(
                        "application/json"
                                        + "(?:[ \\t]*;[ \\t]*charset[ \\t]*="
                                        + "[ \\t]*(?:utf-8|\"utf-8\"))?",
                        Pattern.CASE_INSENSITIVE);

        private final AgentConfig config;

        private final ObjectMapper objectMapper;

        private final BoundedHttpExecutor httpExecutor;

        private final RegistrationResponseReader registrationResponseReader;

        // Constructor

        public ControlPlaneClient(
                        AgentConfig config,
                        ObjectMapper objectMapper) {

                this.config = Objects.requireNonNull(config);

                this.objectMapper = Objects.requireNonNull(objectMapper);

                HttpClient httpClient = HttpClient.newBuilder()
                                .connectTimeout(config.connectTimeout())
                                .followRedirects(HttpClient.Redirect.NEVER)
                                .proxy(HttpClient.Builder.NO_PROXY)
                                .build();

                this.httpExecutor = new BoundedHttpExecutor(httpClient);

                this.registrationResponseReader = new RegistrationResponseReader();
        }

        // Existing health-check functionality

        public boolean checkHealth()
                        throws IOException, InterruptedException {

                HttpRequest request = HttpRequest.newBuilder()
                                .uri(
                                                config.controlPlaneUrl()
                                                                .resolve(HEALTH_ENDPOINT))
                                .timeout(config.requestTimeout())
                                .header("Accept", "application/json")
                                .GET()
                                .build();

                HttpResponse<byte[]> response = httpExecutor.execute(
                                request,
                                config.requestTimeout(),
                                MAXIMUM_HEALTH_RESPONSE_BYTES);

                if (response.statusCode() != 200) {

                        throw new IOException(
                                        "Health check failed with HTTP status "
                                                        + response.statusCode());
                }

                String responseBody = StrictUtf8Decoder.decode(response.body());

                JsonNode body;

                try {

                        body = objectMapper.readTree(responseBody);

                } catch (IOException exception) {

                        throw new IOException(
                                        "Invalid health response JSON");
                }

                return body != null
                                && body.isObject()
                                && "UP".equals(body.path("status").asText());
        }

        // Node registration

        public AgentRegistrationResponse register(
                        AgentRegistrationRequest registrationRequest)
                        throws RegistrationException, InterruptedException {

                HttpRequest request = prepareRegistrationRequest(registrationRequest);

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(
                                        request,
                                        config.requestTimeout(),
                                        MAXIMUM_REGISTRATION_RESPONSE_BYTES);

                } catch (IOException exception) {

                        throw RegistrationFailureClassifier
                                        .transportFailure(exception);
                }

                RegistrationFailureClassifier.requireCreated(
                                response.statusCode());

                if (!hasSupportedJsonContentType(response.headers())) {

                        throw RegistrationFailureClassifier
                                        .invalidContentType();
                }

                AgentRegistrationResponse registrationResponse;

                try {

                        String responseBody = StrictUtf8Decoder.decode(response.body());

                        registrationResponse = registrationResponseReader.read(responseBody);

                } catch (IOException exception) {

                        throw RegistrationFailureClassifier
                                        .invalidResponse();
                }

                if (!registrationRequest.nodeName().equals(
                                registrationResponse.nodeName())) {

                        throw RegistrationFailureClassifier
                                        .nodeNameMismatch();
                }

                return registrationResponse;
        }

        public AgentHeartbeatResponse heartbeat(
                        AgentIdentity identity,
                        AgentHeartbeatRequest heartbeatRequest) throws HeartbeatException, InterruptedException {

                HttpRequest request = prepareHeartbeatRequest(
                                identity,
                                heartbeatRequest);

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(
                                        request,
                                        config.requestTimeout(),
                                        MAXIMUM_HEARTBEAT_RESPONSE_BYTES);

                } catch (HttpTimeoutException exception) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.REQUEST_TIMEOUT);

                } catch (IOException exception) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.TRANSPORT_FAILURE);
                }

                requireSuccessfulHeartbeat(response.statusCode());

                if (!hasSupportedJsonContentType(response.headers())) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.INVALID_CONTENT_TYPE,
                                        response.statusCode());
                }

                AgentHeartbeatResponse heartbeatResponse;

                try {

                        String responseBody = StrictUtf8Decoder.decode(response.body());

                        heartbeatResponse = heartbeatResponseReader.read(responseBody);

                } catch (IOException exception) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.INVALID_RESPONSE,
                                        response.statusCode());
                }

                if (!identity.nodeId().equals(
                                heartbeatResponse.nodeId())

                                || identity.registrationEpoch() != heartbeatResponse.registrationEpoch()

                                || heartbeatRequest.sequence() != heartbeatResponse.acceptedSequence()) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.RESPONSE_IDENTITY_MISMATCH,
                                        response.statusCode());
                }

                return heartbeatResponse;
        }

        private HttpRequest prepareHeartbeatRequest(
                        AgentIdentity identity,
                        AgentHeartbeatRequest heartbeatRequest) throws HeartbeatException {

                try {

                        Objects.requireNonNull(identity);

                        Objects.requireNonNull(heartbeatRequest);

                        if (!identity.matchesControlPlane(
                                        config.controlPlaneUrl())) {

                                throw new IllegalArgumentException(
                                                "Control Plane identity mismatch");
                        }

                        if (identity.registrationEpoch() != heartbeatRequest.registrationEpoch()) {

                                throw new IllegalArgumentException(
                                                "Registration epoch mismatch");
                        }

                        String endpoint = "/api/v1/agents/"
                                        + identity.nodeId()
                                        + "/heartbeat";

                        String requestBody = objectMapper.writeValueAsString(
                                        heartbeatRequest);

                        return HttpRequest.newBuilder()

                                        .uri(
                                                        config.controlPlaneUrl()
                                                                        .resolve(endpoint))

                                        .timeout(config.requestTimeout())

                                        .header("Accept", "application/json")

                                        .header("Content-Type", "application/json")

                                        .header(
                                                        "Authorization",
                                                        "Bearer " + identity.credential())

                                        .POST(
                                                        HttpRequest.BodyPublishers.ofString(
                                                                        requestBody,
                                                                        StandardCharsets.UTF_8))

                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw new HeartbeatException(
                                        HeartbeatFailureReason.REQUEST_PREPARATION_FAILED);
                }
        }

        private static void requireSuccessfulHeartbeat(
                        int status) throws HeartbeatException {

                if (status == 200) {
                        return;
                }

                HeartbeatFailureReason reason = switch (status) {

                        case 400 ->
                                HeartbeatFailureReason.REQUEST_REJECTED;

                        case 401 ->
                                HeartbeatFailureReason.AUTHENTICATION_FAILED;

                        case 403 ->
                                HeartbeatFailureReason.ACCESS_DENIED;

                        case 408 ->
                                HeartbeatFailureReason.REQUEST_TIMEOUT;

                        case 409 ->
                                HeartbeatFailureReason.HEARTBEAT_CONFLICT;

                        case 429 ->
                                HeartbeatFailureReason.RATE_LIMITED;

                        default -> status >= 500 && status <= 599

                                        ? HeartbeatFailureReason.SERVER_ERROR

                                        : HeartbeatFailureReason.UNEXPECTED_HTTP_STATUS;
                };

                throw new HeartbeatException(reason, status);
        }

        // Local request preparation

        private HttpRequest prepareRegistrationRequest(
                        AgentRegistrationRequest registrationRequest) throws RegistrationException {

                if (registrationRequest == null) {

                        throw RegistrationFailureClassifier
                                        .requestPreparationFailed();
                }

                try {

                        String requestBody = objectMapper.writeValueAsString(
                                        registrationRequest);

                        return HttpRequest.newBuilder()
                                        .uri(
                                                        config.controlPlaneUrl()
                                                                        .resolve(REGISTRATION_ENDPOINT))
                                        .timeout(config.requestTimeout())
                                        .header("Accept", "application/json")
                                        .header("Content-Type", "application/json")
                                        .POST(
                                                        HttpRequest.BodyPublishers.ofString(
                                                                        requestBody,
                                                                        StandardCharsets.UTF_8))
                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw RegistrationFailureClassifier
                                        .requestPreparationFailed();
                }
        }

        // Registration response media-type validation

        private static boolean hasSupportedJsonContentType(
                        HttpHeaders headers) {

                List<String> values = headers.allValues("Content-Type");

                if (values.size() != 1) {
                        return false;
                }

                return JSON_CONTENT_TYPE
                                .matcher(values.getFirst().strip())
                                .matches();
        }
}