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
import com.cloudforge.agent.dto.AgentWorkloadStatusRequest;
import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;
import com.cloudforge.agent.json.WorkloadStatusResponseReader;
import com.cloudforge.agent.dto.AgentWorkloadInventoryRequest;
import com.cloudforge.agent.dto.AgentWorkloadInventoryResponse;
import com.cloudforge.agent.json.WorkloadInventoryResponseReader;
import com.cloudforge.agent.workload.report.WorkloadReportException;
import com.cloudforge.agent.workload.report.WorkloadReportFailureReason;
import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;
import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.dto.AgentCommandResultRequest;
import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.agent.json.CommandResultResponseReader;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;

import com.cloudforge.agent.json.CommandAssignmentReader;

import java.util.Optional;
import java.net.http.HttpTimeoutException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public final class ControlPlaneClient {

        private static final String HEALTH_ENDPOINT = "/api/v1/health";

        private static final String REGISTRATION_ENDPOINT = "/api/v1/agents/register";

        private static final int MAXIMUM_HEALTH_RESPONSE_BYTES = 16 * 1024;

        private static final int MAXIMUM_COMMAND_CLAIM_RESPONSE_BYTES = 32 * 1024;

        private final CommandAssignmentReader commandAssignmentReader = new CommandAssignmentReader();

        private final CommandResultResponseReader commandResultResponseReader = new CommandResultResponseReader();

        private static final int MAXIMUM_REGISTRATION_RESPONSE_BYTES = 16 * 1024;

        private static final int MAXIMUM_HEARTBEAT_RESPONSE_BYTES = 16 * 1024;

        private static final int MAXIMUM_WORKLOAD_STATUS_RESPONSE_BYTES = 32 * 1024;

        private static final int MAXIMUM_WORKLOAD_INVENTORY_RESPONSE_BYTES = 4 * 1024;

        private final WorkloadStatusResponseReader workloadStatusResponseReader = new WorkloadStatusResponseReader();

        private final WorkloadInventoryResponseReader workloadInventoryResponseReader = new WorkloadInventoryResponseReader();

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

        /**
         * Sends a workload status report. The report is never
         * repeated after a failure.
         */
        public AgentWorkloadStatusResponse reportWorkloadStatus(
                        AgentIdentity identity,
                        AgentWorkloadStatusRequest statusRequest)
                        throws WorkloadReportException, InterruptedException {

                HttpRequest request;

                try {

                        if (!identity.matchesControlPlane(
                                        config.controlPlaneUrl())
                                        || identity.registrationEpoch() != statusRequest.registrationEpoch()) {

                                throw new IllegalArgumentException(
                                                "Report identity mismatch");
                        }

                        request = HttpRequest.newBuilder()
                                        .uri(config.controlPlaneUrl().resolve(
                                                        "/api/v1/agents/"
                                                                        + identity.nodeId()
                                                                        + "/workloads/status"))
                                        .timeout(config.requestTimeout())
                                        .header("Accept", "application/json")
                                        .header("Content-Type", "application/json")
                                        .header(
                                                        "Authorization",
                                                        "Bearer " + identity.credential())
                                        .POST(HttpRequest.BodyPublishers.ofString(
                                                        objectMapper.writeValueAsString(
                                                                        statusRequest),
                                                        StandardCharsets.UTF_8))
                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.REQUEST_PREPARATION_FAILED);
                }

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(
                                        request,
                                        config.requestTimeout(),
                                        MAXIMUM_WORKLOAD_STATUS_RESPONSE_BYTES);

                } catch (HttpTimeoutException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.REQUEST_TIMEOUT);

                } catch (IOException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.TRANSPORT_FAILURE);
                }

                requireSuccessfulReport(response.statusCode());

                if (!hasSupportedJsonContentType(response.headers())) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.INVALID_CONTENT_TYPE);
                }

                AgentWorkloadStatusResponse statusResponse;

                try {

                        statusResponse = workloadStatusResponseReader.read(
                                        StrictUtf8Decoder.decode(response.body()));

                } catch (IOException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.INVALID_RESPONSE);
                }

                List<UUID> reported = statusRequest.observations()
                                .stream()
                                .map(AgentWorkloadStatusRequest.Observation::workloadId)
                                .toList();

                List<UUID> acknowledged = statusResponse.results()
                                .stream()
                                .map(AgentWorkloadStatusResponse.Result::workloadId)
                                .toList();

                if (!identity.nodeId().equals(statusResponse.nodeId())
                                || identity.registrationEpoch() != statusResponse.registrationEpoch()
                                || statusRequest.sequence() != statusResponse.acceptedSequence()
                                || !reported.equals(acknowledged)) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.RESPONSE_IDENTITY_MISMATCH);
                }

                return statusResponse;
        }

        /**
         * Sends a workload inventory. The inventory is never
         * repeated after a failure.
         */
        public AgentWorkloadInventoryResponse reportWorkloadInventory(
                        AgentIdentity identity,
                        AgentWorkloadInventoryRequest inventoryRequest)
                        throws WorkloadReportException, InterruptedException {

                HttpRequest request;

                try {

                        if (!identity.matchesControlPlane(
                                        config.controlPlaneUrl())
                                        || identity.registrationEpoch() != inventoryRequest.registrationEpoch()) {

                                throw new IllegalArgumentException(
                                                "Inventory identity mismatch");
                        }

                        request = HttpRequest.newBuilder()
                                        .uri(config.controlPlaneUrl().resolve(
                                                        "/api/v1/agents/"
                                                                        + identity.nodeId()
                                                                        + "/workloads/inventory"))
                                        .timeout(config.requestTimeout())
                                        .header("Accept", "application/json")
                                        .header("Content-Type", "application/json")
                                        .header(
                                                        "Authorization",
                                                        "Bearer " + identity.credential())
                                        .POST(HttpRequest.BodyPublishers.ofString(
                                                        objectMapper.writeValueAsString(
                                                                        inventoryRequest),
                                                        StandardCharsets.UTF_8))
                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.REQUEST_PREPARATION_FAILED);
                }

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(
                                        request,
                                        config.requestTimeout(),
                                        MAXIMUM_WORKLOAD_INVENTORY_RESPONSE_BYTES);

                } catch (HttpTimeoutException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.REQUEST_TIMEOUT);

                } catch (IOException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.TRANSPORT_FAILURE);
                }

                requireSuccessfulReport(response.statusCode());

                if (!hasSupportedJsonContentType(response.headers())) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.INVALID_CONTENT_TYPE);
                }

                AgentWorkloadInventoryResponse inventoryResponse;

                try {

                        inventoryResponse = workloadInventoryResponseReader.read(
                                        StrictUtf8Decoder.decode(response.body()));

                } catch (IOException exception) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.INVALID_RESPONSE);
                }

                if (!identity.nodeId().equals(inventoryResponse.nodeId())
                                || identity.registrationEpoch() != inventoryResponse.registrationEpoch()
                                || inventoryRequest.sequence() != inventoryResponse.acceptedSequence()) {

                        throw new WorkloadReportException(
                                        WorkloadReportFailureReason.RESPONSE_IDENTITY_MISMATCH);
                }

                return inventoryResponse;
        }

        private static void requireSuccessfulReport(
                        int status) throws WorkloadReportException {

                if (status == 200) {
                        return;
                }

                throw new WorkloadReportException(switch (status) {

                        case 400 ->
                                WorkloadReportFailureReason.REQUEST_REJECTED;

                        case 401 ->
                                WorkloadReportFailureReason.AUTHENTICATION_FAILED;

                        case 403 ->
                                WorkloadReportFailureReason.ACCESS_DENIED;

                        case 408 ->
                                WorkloadReportFailureReason.REQUEST_TIMEOUT;

                        case 409 ->
                                WorkloadReportFailureReason.REPORT_CONFLICT;

                        case 429 ->
                                WorkloadReportFailureReason.RATE_LIMITED;

                        default -> status >= 500 && status <= 599

                                        ? WorkloadReportFailureReason.SERVER_ERROR

                                        : WorkloadReportFailureReason.UNEXPECTED_HTTP_STATUS;
                });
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

        // ========================================================
        // Command claiming
        // ========================================================

        /**
         * Requests at most one command execution assignment.
         *
         * An empty Optional represents a successful HTTP 204
         * response, not a communication failure.
         *
         * A failed request may have resulted in a committed
         * allocation. This method does not automatically retry
         * command claiming requests.
         */
        public Optional<AgentCommandAssignment> claimCommand(
                        AgentIdentity identity,
                        AgentCommandClaimRequest claimRequest) throws CommandClaimException, InterruptedException {

                HttpRequest request = prepareCommandClaimRequest(
                                identity,
                                claimRequest);

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(

                                        request,

                                        config.requestTimeout(),

                                        MAXIMUM_COMMAND_CLAIM_RESPONSE_BYTES);

                } catch (HttpTimeoutException exception) {

                        throw new CommandClaimException(
                                        CommandClaimFailureReason.REQUEST_TIMEOUT);

                } catch (IOException exception) {

                        throw new CommandClaimException(
                                        CommandClaimFailureReason.TRANSPORT_FAILURE);
                }

                int status = response.statusCode();

                requireSuccessfulCommandClaim(status);

                // HTTP 204 means that no command was allocated.

                if (status == 204) {

                        if (response.body() == null
                                        || response.body().length != 0) {

                                throw new CommandClaimException(

                                                CommandClaimFailureReason.INVALID_RESPONSE,

                                                status);
                        }

                        return Optional.empty();
                }

                // HTTP 200 must contain a supported JSON response.

                if (!hasSupportedJsonContentType(
                                response.headers())) {

                        throw new CommandClaimException(

                                        CommandClaimFailureReason.INVALID_CONTENT_TYPE,

                                        status);
                }

                AgentCommandAssignment assignment;

                try {

                        String responseBody = StrictUtf8Decoder.decode(
                                        response.body());

                        assignment = commandAssignmentReader.read(
                                        responseBody);

                } catch (IOException exception) {

                        throw new CommandClaimException(

                                        CommandClaimFailureReason.INVALID_RESPONSE,

                                        status);
                }

                // Verify that the assignment belongs to this
                // Agent and its current registration generation.

                if (!assignment.matchesIdentity(

                                identity.nodeId(),

                                identity.registrationEpoch()

                )) {

                        throw new CommandClaimException(

                                        CommandClaimFailureReason.RESPONSE_IDENTITY_MISMATCH,

                                        status);
                }

                return Optional.of(assignment);
        }

        // ========================================================
        // Command claim request preparation
        // ========================================================

        private HttpRequest prepareCommandClaimRequest(
                        AgentIdentity identity,
                        AgentCommandClaimRequest claimRequest) throws CommandClaimException {

                try {

                        Objects.requireNonNull(identity);

                        Objects.requireNonNull(claimRequest);

                        // Prevent sending persisted credentials
                        // to a different Control Plane.

                        if (!identity.matchesControlPlane(
                                        config.controlPlaneUrl())) {

                                throw new IllegalArgumentException(
                                                "Control Plane identity mismatch");
                        }

                        // Prevent requests using a different
                        // registration generation.

                        if (identity.registrationEpoch() != claimRequest.registrationEpoch()) {

                                throw new IllegalArgumentException(
                                                "Registration epoch mismatch");
                        }

                        String endpoint = "/api/v1/agents/"

                                        + identity.nodeId()

                                        + "/commands/claim";

                        String requestBody = objectMapper.writeValueAsString(
                                        claimRequest);

                        return HttpRequest.newBuilder()

                                        .uri(
                                                        config.controlPlaneUrl()
                                                                        .resolve(endpoint))

                                        .timeout(
                                                        config.requestTimeout())

                                        .header(
                                                        "Accept",
                                                        "application/json")

                                        .header(
                                                        "Content-Type",
                                                        "application/json")

                                        .header(
                                                        "Authorization",
                                                        "Bearer " + identity.credential())

                                        .POST(
                                                        HttpRequest.BodyPublishers.ofString(

                                                                        requestBody,

                                                                        StandardCharsets.UTF_8))

                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw new CommandClaimException(

                                        CommandClaimFailureReason.REQUEST_PREPARATION_FAILED);
                }
        }

        // ========================================================
        // Command claim HTTP status classification
        // ========================================================

        private static void requireSuccessfulCommandClaim(
                        int status) throws CommandClaimException {

                if (status == 200 || status == 204) {

                        return;
                }

                CommandClaimFailureReason reason = switch (status) {

                        case 400 ->
                                CommandClaimFailureReason.REQUEST_REJECTED;

                        case 401 ->
                                CommandClaimFailureReason.AUTHENTICATION_FAILED;

                        case 403 ->
                                CommandClaimFailureReason.ACCESS_DENIED;

                        case 408 ->
                                CommandClaimFailureReason.REQUEST_TIMEOUT;

                        case 409 ->
                                CommandClaimFailureReason.CLAIM_CONFLICT;

                        case 429 ->
                                CommandClaimFailureReason.RATE_LIMITED;

                        default -> status >= 500 && status <= 599

                                        ? CommandClaimFailureReason.SERVER_ERROR

                                        : CommandClaimFailureReason.UNEXPECTED_HTTP_STATUS;
                };

                throw new CommandClaimException(
                                reason,
                                status);
        }

        // ============================================================
        // Command result submission
        // ============================================================

        /**
         * Submits a definitive execution result for an original
         * command assignment.
         *
         * The method performs one application-level HTTP submission.
         * It does not automatically retry, reexecute commands or
         * modify local execution state.
         *
         * An uncertain submission failure does not establish whether
         * the Control Plane committed the result.
         */
        public AgentCommandResultResponse submitCommandResult(
                        AgentIdentity identity,
                        AgentCommandAssignment assignment,
                        AgentCommandResultRequest request) throws CommandResultException, InterruptedException {

                HttpRequest httpRequest = prepareCommandResultRequest(
                                identity,
                                assignment,
                                request);

                HttpResponse<byte[]> response;

                try {

                        response = httpExecutor.execute(
                                        httpRequest,
                                        config.requestTimeout(),
                                        CommandLimits.MAX_RESULT_RESPONSE_BYTES);

                } catch (HttpTimeoutException exception) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.REQUEST_TIMEOUT);

                } catch (IOException exception) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.TRANSPORT_FAILURE);
                }

                validateCommandResultHttpStatus(
                                response.statusCode());

                if (!hasSupportedJsonContentType(response.headers())) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.INVALID_CONTENT_TYPE,
                                        response.statusCode());
                }

                AgentCommandResultResponse acknowledgement;

                try {

                        byte[] responseBody = response.body();

                        if (responseBody == null
                                        || !CommandLimits.isValidResultResponseSize(
                                                        responseBody.length)) {

                                throw new IOException(
                                                "Invalid command result response body");
                        }

                        String responseJson = StrictUtf8Decoder.decode(responseBody);

                        acknowledgement = commandResultResponseReader.read(responseJson);

                } catch (IOException exception) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.INVALID_RESPONSE,
                                        response.statusCode());
                }

                if (!acknowledgement.acknowledges(
                                assignment,
                                request)) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.ACKNOWLEDGEMENT_MISMATCH,
                                        response.statusCode());
                }

                return acknowledgement;
        }

        // ============================================================
        // Result request preparation
        // ============================================================

        private HttpRequest prepareCommandResultRequest(
                        AgentIdentity identity,
                        AgentCommandAssignment assignment,
                        AgentCommandResultRequest request) throws CommandResultException {

                try {

                        Objects.requireNonNull(identity);
                        Objects.requireNonNull(assignment);
                        Objects.requireNonNull(request);
                        if (!identity.matchesControlPlane(
                                        config.controlPlaneUrl())) {

                                throw new IllegalArgumentException(
                                                "Agent identity Control Plane mismatch");
                        }
                        validateCommandResultSubmissionIdentity(
                                        identity,
                                        assignment,
                                        request);

                        byte[] requestBody = objectMapper.writer()
                                        .without(
                                                        com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT)
                                        .writeValueAsBytes(
                                                        createCommandResultRequestBody(request));

                        if (!CommandLimits.isValidResultRequestSize(
                                        requestBody.length)) {

                                throw new IllegalArgumentException(
                                                "Invalid command result request size");
                        }

                        URI endpoint = config.controlPlaneUrl().resolve(
                                        "/api/v1/agents/"
                                                        + identity.nodeId()
                                                        + "/commands/"
                                                        + assignment.commandId()
                                                        + "/result");

                        return HttpRequest.newBuilder(endpoint)
                                        .timeout(config.requestTimeout())
                                        .header(
                                                        "Authorization",
                                                        "Bearer " + identity.credential())
                                        .header("Content-Type", "application/json")
                                        .header("Accept", "application/json")
                                        .POST(
                                                        HttpRequest.BodyPublishers
                                                                        .ofByteArray(requestBody))
                                        .build();

                } catch (IOException | RuntimeException exception) {

                        throw new CommandResultException(
                                        CommandResultFailureReason.REQUEST_PREPARATION_FAILED);
                }
        }

        // ============================================================
        // Explicit result request JSON contract
        // ============================================================

        private com.fasterxml.jackson.databind.node.ObjectNode createCommandResultRequestBody(
                        AgentCommandResultRequest request) {

                com.fasterxml.jackson.databind.node.ObjectNode body = objectMapper.createObjectNode();

                body.put(
                                "attemptId",
                                request.attemptId().toString());

                body.put(
                                "registrationEpoch",
                                request.registrationEpoch());

                body.put(
                                "leaseToken",
                                request.leaseToken());

                body.put(
                                "status",
                                request.status().name());

                if (request.result() == null) {

                        body.putNull("result");

                } else {

                        body.set("result", request.result());
                }

                if (request.errorCode() == null) {

                        body.putNull("errorCode");

                } else {

                        body.put("errorCode", request.errorCode());
                }

                if (request.errorMessage() == null) {

                        body.putNull("errorMessage");

                } else {

                        body.put("errorMessage", request.errorMessage());
                }

                return body;
        }

        // ============================================================
        // Local submission identity validation
        // ============================================================

        private static void validateCommandResultSubmissionIdentity(
                        AgentIdentity identity,
                        AgentCommandAssignment assignment,
                        AgentCommandResultRequest request) {

                if (!assignment.matchesIdentity(
                                identity.nodeId(),
                                identity.registrationEpoch())) {

                        throw new IllegalArgumentException(
                                        "Command assignment identity mismatch");
                }

                if (!assignment.attemptId().equals(
                                request.attemptId())) {

                        throw new IllegalArgumentException(
                                        "Command result attempt mismatch");
                }

                if (assignment.registrationEpoch() != request.registrationEpoch()) {

                        throw new IllegalArgumentException(
                                        "Command result registration epoch mismatch");
                }

                if (!assignment.leaseToken().equals(
                                request.leaseToken())) {

                        throw new IllegalArgumentException(
                                        "Command result lease token mismatch");
                }
        }

        // ============================================================
        // HTTP result submission status classification
        // ============================================================

        private static void validateCommandResultHttpStatus(
                        int statusCode) throws CommandResultException {

                if (statusCode == 200) {

                        return;
                }

                CommandResultFailureReason reason = switch (statusCode) {

                        case 400 ->
                                CommandResultFailureReason.REQUEST_REJECTED;

                        case 401 ->
                                CommandResultFailureReason.AUTHENTICATION_FAILED;

                        case 403 ->
                                CommandResultFailureReason.ACCESS_DENIED;

                        case 408 ->
                                CommandResultFailureReason.REQUEST_TIMEOUT;

                        case 409 ->
                                CommandResultFailureReason.RESULT_CONFLICT;

                        case 413 ->
                                CommandResultFailureReason.REQUEST_TOO_LARGE;

                        case 415 ->
                                CommandResultFailureReason.UNSUPPORTED_MEDIA_TYPE;

                        case 429 ->
                                CommandResultFailureReason.RATE_LIMITED;

                        default -> {

                                if (statusCode >= 500
                                                && statusCode <= 599) {

                                        yield CommandResultFailureReason.SERVER_ERROR;
                                }

                                yield CommandResultFailureReason.UNEXPECTED_HTTP_STATUS;
                        }
                };

                throw new CommandResultException(
                                reason,
                                statusCode);
        }

}