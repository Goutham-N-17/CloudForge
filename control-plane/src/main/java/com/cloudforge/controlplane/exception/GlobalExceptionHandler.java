
package com.cloudforge.controlplane.exception;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.GatewayAuthenticationException;
import com.cloudforge.controlplane.audit.exception.InvalidAuditQueryException;
import com.cloudforge.controlplane.audit.web.AuditContext;
import com.cloudforge.controlplane.auth.exception.MonitoringAuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.exception.OperatorAuthenticationException;
import com.cloudforge.controlplane.auth.exception.ProjectAccessException;
import com.cloudforge.controlplane.deployment.exception.DeploymentOperationException;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.deployment.exception.InvalidDeploymentException;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;
import com.cloudforge.controlplane.node.exception.NodeQueryException;
import com.cloudforge.controlplane.provisioning.exception.InvalidProvisioningRequestException;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.exception.UnschedulableWorkloadException;
import com.cloudforge.controlplane.workload.exception.WorkloadReportException;
import com.cloudforge.controlplane.command.exception.CommandClaimException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.validation.CommandResultValidationException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.HandlerMapping;

import java.time.Clock;
import java.util.Objects;

@RestControllerAdvice
public class GlobalExceptionHandler {

        private static final Logger LOGGER = LoggerFactory.getLogger(
                        GlobalExceptionHandler.class);

        private static final String INTERNAL_ERROR_MESSAGE = "An unexpected internal error occurred";

        private static final int MAX_PATH_LENGTH = 512;

        private final Clock clock;

        public GlobalExceptionHandler(Clock clock) {

                this.clock = Objects.requireNonNull(
                                clock,
                                "Clock is required");
        }

        // ==========================================
        // Node authentication
        // ==========================================

        @ExceptionHandler(AuthenticationException.class)
        public ResponseEntity<ApiErrorResponse> handleAuthentication(

                        AuthenticationException exception,

                        HttpServletRequest request

        ) {

                HttpHeaders headers = new HttpHeaders();

                headers.set(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer");

                return buildResponse(
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_FAILED",
                                "Node authentication failed",
                                request,
                                headers);
        }

        // ==========================================
        // Operator authentication
        // ==========================================

        @ExceptionHandler(OperatorAuthenticationException.class)
        public ResponseEntity<ApiErrorResponse> handleOperatorAuthentication(

                        OperatorAuthenticationException exception,

                        HttpServletRequest request

        ) {

                HttpHeaders headers = new HttpHeaders();

                headers.set(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer");

                return buildResponse(
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_FAILED",
                                "Operator authentication failed",
                                request,
                                headers);
        }

        // ==========================================
        // Gateway authentication
        // ==========================================

        @ExceptionHandler(GatewayAuthenticationException.class)
        public ResponseEntity<ApiErrorResponse> handleGatewayAuthentication(

                        GatewayAuthenticationException exception,

                        HttpServletRequest request

        ) {

                HttpHeaders headers = new HttpHeaders();

                headers.set(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer");

                return buildResponse(
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_FAILED",
                                "Gateway authentication failed",
                                request,
                                headers);
        }

        // ==========================================
        // Monitoring authentication
        // ==========================================

        @ExceptionHandler(MonitoringAuthenticationException.class)
        public ResponseEntity<ApiErrorResponse> handleMonitoringAuthentication(

                        MonitoringAuthenticationException exception,

                        HttpServletRequest request

        ) {

                HttpHeaders headers = new HttpHeaders();

                headers.set(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer");

                return buildResponse(
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_FAILED",
                                "Monitoring authentication failed",
                                request,
                                headers);
        }

        // ==========================================
        // Project access
        // ==========================================

        @ExceptionHandler(ProjectAccessException.class)
        public ResponseEntity<ApiErrorResponse> handleProjectAccess(
                        ProjectAccessException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case AUTHENTICATION_FAILED -> {

                                HttpHeaders headers = new HttpHeaders();

                                headers.set(
                                                HttpHeaders.WWW_AUTHENTICATE,
                                                "Bearer");

                                yield buildResponse(
                                                HttpStatus.UNAUTHORIZED,
                                                "AUTHENTICATION_FAILED",
                                                "Project authentication failed",
                                                request,
                                                headers);
                        }

                        // The same answer whether the project exists.
                        case ACCESS_DENIED -> buildResponse(
                                        HttpStatus.FORBIDDEN,
                                        "ACCESS_DENIED",
                                        "Project access denied",
                                        request);

                        case INVALID_PROJECT_NAME -> buildResponse(
                                        HttpStatus.BAD_REQUEST,
                                        "VALIDATION_FAILED",
                                        "The project name is not valid",
                                        request);

                        case INVALID_TOKEN_LIFETIME -> buildResponse(
                                        HttpStatus.BAD_REQUEST,
                                        "VALIDATION_FAILED",
                                        "lifetimeDays must be from 1 to 365",
                                        request);

                        case RESOURCE_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Project or token was not found",
                                        request);

                        case TOKEN_LIMIT_REACHED -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "TOKEN_LIMIT_REACHED",
                                        "The project has too many active tokens",
                                        request);
                };
        }

        // ==========================================
        // Managed databases
        // ==========================================

        @ExceptionHandler(InvalidAuditQueryException.class)
        public ResponseEntity<ApiErrorResponse> handleInvalidAuditQuery(
                        InvalidAuditQueryException exception,
                        HttpServletRequest request) {

                // The message names the rule, not the value.

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "VALIDATION_FAILED",
                                exception.getMessage(),
                                request);
        }

        // ==========================================
        // Read endpoints of the dashboard
        // ==========================================

        @ExceptionHandler(InvalidQueryException.class)
        public ResponseEntity<ApiErrorResponse> handleInvalidQuery(
                        InvalidQueryException exception,
                        HttpServletRequest request) {

                // The message names the rule, not the value.

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "VALIDATION_FAILED",
                                exception.getMessage(),
                                request);
        }

        @ExceptionHandler(NodeQueryException.class)
        public ResponseEntity<ApiErrorResponse> handleNodeQuery(
                        NodeQueryException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case NODE_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Node was not found",
                                        request);

                        case INVALID_NODE_ID, INVALID_PAGINATION ->
                                buildResponse(
                                        HttpStatus.BAD_REQUEST,
                                        "VALIDATION_FAILED",
                                        exception.getReason()
                                                .getSafeMessage(),
                                        request);
                };
        }

        @ExceptionHandler(InvalidProvisioningRequestException.class)
        public ResponseEntity<ApiErrorResponse> handleInvalidProvisioning(
                        InvalidProvisioningRequestException exception,
                        HttpServletRequest request) {

                // The message names the rule, not the value.

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "VALIDATION_FAILED",
                                exception.getMessage(),
                                request);
        }

        @ExceptionHandler(ProvisioningException.class)
        public ResponseEntity<ApiErrorResponse> handleProvisioning(
                        ProvisioningException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case PROVISIONING_DISABLED -> buildResponse(
                                        HttpStatus.SERVICE_UNAVAILABLE,
                                        "PROVISIONING_DISABLED",
                                        "Managed databases are not enabled",
                                        request);

                        case PROJECT_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Project was not found",
                                        request);

                        case DATABASE_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Managed database was not found",
                                        request);

                        case DATABASE_NAME_IN_USE -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "DATABASE_NAME_IN_USE",
                                        "The project already has a database with this name",
                                        request);

                        case DATABASE_LIMIT_REACHED -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "DATABASE_LIMIT_REACHED",
                                        "The project cannot have more databases",
                                        request);

                        case DATABASE_NOT_READY -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "DATABASE_NOT_READY",
                                        "The managed database is not ready",
                                        request);

                        case DATABASE_BUSY -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "DATABASE_BUSY",
                                        "Another operation is working on the managed database",
                                        request);

                        case MANAGED_SERVER_UNAVAILABLE -> buildResponse(
                                        HttpStatus.SERVICE_UNAVAILABLE,
                                        "MANAGED_SERVER_UNAVAILABLE",
                                        "The managed database server cannot be used",
                                        request);

                        case MANAGED_SERVER_ERROR -> buildResponse(
                                        HttpStatus.BAD_GATEWAY,
                                        "MANAGED_SERVER_ERROR",
                                        "The managed database server did not complete the operation",
                                        request);

                        case CONFIRMATION_MISMATCH -> buildResponse(
                                        HttpStatus.BAD_REQUEST,
                                        "CONFIRMATION_MISMATCH",
                                        "The name does not confirm this managed database",
                                        request);

                        case STORAGE_CAPACITY_EXHAUSTED -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "STORAGE_CAPACITY_EXHAUSTED",
                                        "The storage pool cannot reserve the requested capacity",
                                        request);
                };
        }

        // ==========================================
        // Deployment failures
        // ==========================================

        @ExceptionHandler(InvalidDeploymentException.class)
        public ResponseEntity<ApiErrorResponse> handleInvalidDeployment(
                        InvalidDeploymentException exception,
                        HttpServletRequest request) {

                // The message names the rule, not the value.

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "VALIDATION_FAILED",
                                exception.getMessage(),
                                request);
        }

        @ExceptionHandler(IdempotencyConflictException.class)
        public ResponseEntity<ApiErrorResponse> handleIdempotencyConflict(
                        IdempotencyConflictException exception,
                        HttpServletRequest request) {

                return buildResponse(
                                HttpStatus.CONFLICT,
                                "IDEMPOTENCY_CONFLICT",
                                "The idempotency key was used for a different request",
                                request);
        }

        @ExceptionHandler(UnschedulableWorkloadException.class)
        public ResponseEntity<ApiErrorResponse> handleUnschedulable(
                        UnschedulableWorkloadException exception,
                        HttpServletRequest request) {

                // Contains only reason names and node counts.

                return buildResponse(
                                HttpStatus.CONFLICT,
                                "NO_SUITABLE_NODE",
                                exception.getMessage(),
                                request);
        }

        @ExceptionHandler(PlacementException.class)
        public ResponseEntity<ApiErrorResponse> handlePlacement(
                        PlacementException exception,
                        HttpServletRequest request) {

                return buildResponse(
                                HttpStatus.CONFLICT,
                                exception.getReason().name(),
                                "The node of the deployment cannot run it now",
                                request);
        }

        @ExceptionHandler(DeploymentOperationException.class)
        public ResponseEntity<ApiErrorResponse> handleDeploymentOperation(
                        DeploymentOperationException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case DEPLOYMENT_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Deployment was not found",
                                        request);

                        case OPERATION_IN_PROGRESS -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "OPERATION_IN_PROGRESS",
                                        "The previous operation has not finished",
                                        request);
                };
        }

        // ==========================================
        // Workload status reports
        // ==========================================

        @ExceptionHandler(WorkloadReportException.class)
        public ResponseEntity<ApiErrorResponse> handleWorkloadReport(
                        WorkloadReportException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case INVALID_REQUEST ->
                                validationError(request);

                        case REGISTRATION_EPOCH_MISMATCH -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "REGISTRATION_EPOCH_MISMATCH",
                                        "Node registration epoch does not match",
                                        request);

                        case STALE_REPORT -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "STALE_REPORT",
                                        "Report sequence is stale or duplicated",
                                        request);

                        case NODE_NOT_ELIGIBLE -> buildResponse(
                                        HttpStatus.FORBIDDEN,
                                        "ACCESS_DENIED",
                                        "Node access denied",
                                        request);
                };
        }

        // ==========================================
        // Node authorization
        // ==========================================

        @ExceptionHandler(NodeAccessDeniedException.class)
        public ResponseEntity<ApiErrorResponse> handleAccessDenied(

                        NodeAccessDeniedException exception,

                        HttpServletRequest request

        ) {

                return buildResponse(
                                HttpStatus.FORBIDDEN,
                                "ACCESS_DENIED",
                                "Node access denied",
                                request);
        }

        // ==========================================
        // Enrollment token failures
        // ==========================================

        @ExceptionHandler(EnrollmentTokenException.class)
        public ResponseEntity<ApiErrorResponse> handleEnrollmentToken(

                        EnrollmentTokenException exception,

                        HttpServletRequest request

        ) {

                return switch (exception.getReason()) {

                        case INVALID_TOKEN,
                                        TOKEN_EXPIRED,
                                        TOKEN_CONSUMED,
                                        TOKEN_REVOKED -> {

                                HttpHeaders headers = new HttpHeaders();

                                headers.set(
                                                HttpHeaders.WWW_AUTHENTICATE,
                                                "CloudForgeEnrollment");

                                yield buildResponse(
                                                HttpStatus.UNAUTHORIZED,
                                                "INVALID_ENROLLMENT_TOKEN",
                                                "Enrollment token is invalid or unavailable",
                                                request,
                                                headers);
                        }

                        case INVALID_LIFETIME,
                                        INVALID_DESCRIPTION ->
                                buildResponse(
                                                HttpStatus.BAD_REQUEST,
                                                "VALIDATION_FAILED",
                                                "Enrollment token parameters are invalid",
                                                request);

                        case TOKEN_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Enrollment token was not found",
                                        request);

                        case REVOCATION_NOT_ALLOWED -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "RESOURCE_CONFLICT",
                                        "Enrollment token cannot be revoked",
                                        request);
                };
        }

        // ==========================================
        // Node credential management failures
        // ==========================================
        // ========================================================
        // Command result reporting failures
        // ========================================================

        @ExceptionHandler(CommandResultRejectedException.class)
        public ResponseEntity<ApiErrorResponse> handleCommandResult(
                        CommandResultRejectedException exception,
                        HttpServletRequest request) {

                return switch (exception.reason()) {

                        // =================================================
                        // A. Resource and execution authorization failures
                        // =================================================

                        case COMMAND_NOT_FOUND,
                                        COMMAND_OWNERSHIP_MISMATCH,
                                        ATTEMPT_NOT_FOUND,
                                        INVALID_LEASE_TOKEN ->

                                buildResponse(
                                                HttpStatus.FORBIDDEN,
                                                "ACCESS_DENIED",
                                                "Node access denied",
                                                request);

                        // =================================================
                        // B. Registration identity conflicts
                        // =================================================

                        case REGISTRATION_EPOCH_MISMATCH ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "REGISTRATION_EPOCH_MISMATCH",
                                                "Node registration epoch does not match",
                                                request);

                        case ATTEMPT_EPOCH_MISMATCH ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "ATTEMPT_EPOCH_MISMATCH",
                                                "Execution attempt registration epoch does not match",
                                                request);

                        // =================================================
                        // C. Execution attempt conflicts
                        // =================================================

                        case STALE_ATTEMPT ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "STALE_ATTEMPT",
                                                "Execution attempt is no longer current",
                                                request);

                        // =================================================
                        // D. Command lifecycle conflicts
                        // =================================================

                        case COMMAND_NOT_CLAIMED ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "COMMAND_NOT_CLAIMED",
                                                "Command cannot accept a new execution result",
                                                request);

                        case ATTEMPT_NOT_CLAIMED ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "ATTEMPT_NOT_CLAIMED",
                                                "Execution attempt cannot accept a new result",
                                                request);

                        // =================================================
                        // E. Execution expiration conflicts
                        // =================================================

                        case COMMAND_EXPIRED ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "COMMAND_EXPIRED",
                                                "Command validity period has expired",
                                                request);

                        case LEASE_EXPIRED ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "LEASE_EXPIRED",
                                                "Execution lease has expired",
                                                request);

                        // =================================================
                        // F. Invalid server completion timestamp
                        // =================================================

                        case INVALID_COMPLETION_TIME -> {

                                // Completion timestamps are generated by
                                // the Control Plane, not the Node Agent.
                                //
                                // Never expose internal timestamp diagnostics.

                                LOGGER.error(
                                                "Command result reporting failed timestamp validation");

                                yield internalError(request);
                        }

                        // =================================================
                        // G. Conflicting committed execution result
                        // =================================================

                        case RESULT_MISMATCH ->

                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "RESULT_MISMATCH",
                                                "Submitted result conflicts with the committed execution result",
                                                request);
                };
        }

        // ========================================================
        // Command result content validation failures
        // ========================================================

        @ExceptionHandler(CommandResultValidationException.class)
        public ResponseEntity<ApiErrorResponse> handleCommandResultValidation(
                        CommandResultValidationException exception,
                        HttpServletRequest request) {

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "INVALID_REQUEST",
                                "The request is invalid",
                                request);
        }

        @ExceptionHandler(CredentialConflictException.class)
        public ResponseEntity<ApiErrorResponse> handleCredentialConflict(

                        CredentialConflictException exception,

                        HttpServletRequest request

        ) {

                return switch (exception.getReason()) {

                        case NODE_NOT_FOUND -> buildResponse(
                                        HttpStatus.NOT_FOUND,
                                        "RESOURCE_NOT_FOUND",
                                        "Node was not found",
                                        request);

                        case NODE_NOT_ELIGIBLE,
                                        ACTIVE_CREDENTIAL_EXISTS,
                                        ACTIVE_CREDENTIAL_NOT_FOUND ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "CREDENTIAL_CONFLICT",
                                                "Credential operation conflicts with the current state",
                                                request);

                        case INVALID_REVOCATION_REASON -> buildResponse(
                                        HttpStatus.BAD_REQUEST,
                                        "VALIDATION_FAILED",
                                        "Credential revocation reason is invalid",
                                        request);

                        case INVALID_CREDENTIAL_TIMESTAMP -> {

                                LOGGER.error(
                                                "Credential operation failed timestamp validation");

                                yield internalError(request);
                        }
                };
        }

        // ==========================================
        // Invalid HTTP request
        // ==========================================

        @ExceptionHandler({

                        HttpMessageNotReadableException.class,

                        MethodArgumentTypeMismatchException.class,

                        ServletRequestBindingException.class

        })
        public ResponseEntity<ApiErrorResponse> handleInvalidRequest(

                        Exception exception,

                        HttpServletRequest request

        ) {

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "INVALID_REQUEST",
                                "The request is invalid",
                                request);
        }

        // ==========================================
        // Request validation
        // ==========================================

        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ApiErrorResponse> handleBeanValidation(

                        MethodArgumentNotValidException exception,

                        HttpServletRequest request

        ) {

                return validationError(request);
        }

        @ExceptionHandler(HandlerMethodValidationException.class)
        public ResponseEntity<ApiErrorResponse> handleMethodValidation(

                        HandlerMethodValidationException exception,

                        HttpServletRequest request

        ) {

                // A return-value validation failure indicates
                // a server defect, not an invalid client request.

                if (exception.isForReturnValue()) {

                        LOGGER.error(
                                        "Controller return-value validation failed");

                        return internalError(request);
                }

                return validationError(request);
        }

        // ==========================================
        // Node registration failures
        // ==========================================

        @ExceptionHandler(NodeRegistrationException.class)
        public ResponseEntity<ApiErrorResponse> handleNodeRegistration(
                        NodeRegistrationException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case INVALID_REQUEST ->
                                validationError(request);

                        case NODE_NAME_CONFLICT -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "NODE_NAME_CONFLICT",
                                        "A node with this name already exists",
                                        request);
                };
        }

        // ==========================================
        // Node heartbeat failures
        // ==========================================

        @ExceptionHandler(NodeHeartbeatException.class)
        public ResponseEntity<ApiErrorResponse> handleNodeHeartbeat(
                        NodeHeartbeatException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case INVALID_REQUEST,
                                        INVALID_RESOURCE_USAGE ->
                                validationError(request);

                        case REGISTRATION_EPOCH_MISMATCH ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "REGISTRATION_EPOCH_MISMATCH",
                                                "Node registration epoch does not match",
                                                request);

                        case STALE_HEARTBEAT -> buildResponse(
                                        HttpStatus.CONFLICT,
                                        "STALE_HEARTBEAT",
                                        "Heartbeat sequence is stale or duplicated",
                                        request);

                        case NODE_NOT_ELIGIBLE -> buildResponse(
                                        HttpStatus.FORBIDDEN,
                                        "ACCESS_DENIED",
                                        "Node access denied",
                                        request);

                        case INVALID_TIMESTAMP -> {

                                LOGGER.error(
                                                "Heartbeat operation failed timestamp validation");

                                yield internalError(request);
                        }
                };
        }

        // ==========================================
        // Command claiming failures
        // ==========================================

        @ExceptionHandler(CommandClaimException.class)
        public ResponseEntity<ApiErrorResponse> handleCommandClaim(
                        CommandClaimException exception,
                        HttpServletRequest request) {

                return switch (exception.getReason()) {

                        case REGISTRATION_EPOCH_MISMATCH ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "REGISTRATION_EPOCH_MISMATCH",
                                                "Node registration epoch does not match",
                                                request);

                        case NODE_NOT_ELIGIBLE ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "NODE_NOT_ELIGIBLE",
                                                "Node is not eligible to claim commands",
                                                request);

                        case NODE_HEARTBEAT_MISSING ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "NODE_HEARTBEAT_MISSING",
                                                "Node has no accepted heartbeat",
                                                request);

                        case NODE_HEARTBEAT_STALE ->
                                buildResponse(
                                                HttpStatus.CONFLICT,
                                                "NODE_HEARTBEAT_STALE",
                                                "Node heartbeat is stale",
                                                request);

                        case INVALID_SERVER_TIMESTAMP -> {

                                LOGGER.error(
                                                "Command claiming failed timestamp validation");

                                yield internalError(request);
                        }
                };
        }

        @ExceptionHandler(ConstraintViolationException.class)
        public ResponseEntity<ApiErrorResponse> handleConstraintViolation(

                        ConstraintViolationException exception,

                        HttpServletRequest request

        ) {

                // A generic constraint violation may originate
                // from internal service or persistence validation.
                // Its origin cannot always be safely classified
                // as an invalid HTTP request.

                LOGGER.error(
                                "Application constraint validation failed");

                return internalError(request);
        }

        // ==========================================
        // Framework and unexpected application errors
        // ==========================================
        // ==========================================
        // Response content negotiation failure
        // ==========================================

        @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
        public ResponseEntity<Void> handleNotAcceptable(
                        HttpMediaTypeNotAcceptableException exception) {

                HttpHeaders headers = new HttpHeaders();

                headers.setCacheControl("no-store");

                if (!exception.getSupportedMediaTypes().isEmpty()) {

                        headers.setAccept(
                                        exception.getSupportedMediaTypes());
                }

                return ResponseEntity
                                .status(HttpStatus.NOT_ACCEPTABLE)
                                .headers(headers)
                                .build();
        }

        @ExceptionHandler(Exception.class)
        public ResponseEntity<ApiErrorResponse> handleUnexpectedException(

                        Exception exception,

                        HttpServletRequest request

        ) {

                // Preserve Spring MVC's known HTTP error semantics.

                if (exception instanceof ErrorResponse errorResponse) {

                        return handleFrameworkError(
                                        errorResponse,
                                        request);
                }

                // Do not log exception messages or stack traces
                // through this handler. They may contain secrets,
                // rejected values or database exception details.

                LOGGER.error(
                                "Unhandled API exception of type {}",
                                exception.getClass().getName());

                return internalError(request);
        }

        private ResponseEntity<ApiErrorResponse> handleFrameworkError(

                        ErrorResponse errorResponse,

                        HttpServletRequest request

        ) {

                HttpStatusCode status = errorResponse.getStatusCode();

                if (!status.isError()) {

                        LOGGER.error(
                                        "Unexpected non-error framework exception status");

                        return internalError(request);
                }

                if (status.is5xxServerError()) {

                        LOGGER.error(
                                        "Framework server error with status {}",
                                        status.value());

                        return buildResponse(
                                        status,
                                        "INTERNAL_ERROR",
                                        INTERNAL_ERROR_MESSAGE,
                                        request);
                }

                // Preserve only recognized protocol headers.
                // Do not copy arbitrary exception-supplied headers.

                HttpHeaders headers = new HttpHeaders();

                HttpHeaders sourceHeaders = errorResponse.getHeaders();

                if (status.value() == 405) {

                        headers.setAllow(
                                        sourceHeaders.getAllow());
                }

                if (status.value() == 415) {

                        headers.setAccept(
                                        sourceHeaders.getAccept());
                }

                if (status.value() == 401) {

                        headers.set(
                                        HttpHeaders.WWW_AUTHENTICATE,
                                        "Bearer");
                }

                String code = switch (status.value()) {

                        case 400 -> "INVALID_REQUEST";

                        case 401 -> "AUTHENTICATION_FAILED";

                        case 403 -> "ACCESS_DENIED";

                        case 404 -> "RESOURCE_NOT_FOUND";

                        case 405 -> "METHOD_NOT_ALLOWED";

                        case 406 -> "NOT_ACCEPTABLE";

                        case 409 -> "RESOURCE_CONFLICT";

                        case 413 -> "PAYLOAD_TOO_LARGE";

                        case 415 -> "UNSUPPORTED_MEDIA_TYPE";

                        case 429 -> "TOO_MANY_REQUESTS";

                        default -> "REQUEST_FAILED";
                };

                String message = switch (status.value()) {

                        case 400 -> "The request is invalid";

                        case 401 -> "Authentication failed";

                        case 403 -> "Access denied";

                        case 404 -> "The requested resource was not found";

                        case 405 -> "The HTTP method is not supported";

                        case 406 -> "The requested response media type is not supported";

                        case 409 -> "The request conflicts with the current state";

                        case 413 -> "The request payload is too large";

                        case 415 -> "The request media type is not supported";

                        case 429 -> "Too many requests";

                        default -> "The request could not be completed";
                };

                return buildResponse(
                                status,
                                code,
                                message,
                                request,
                                headers);
        }

        // ==========================================
        // Standard error response helpers
        // ==========================================

        private ResponseEntity<ApiErrorResponse> validationError(HttpServletRequest request) {

                return buildResponse(
                                HttpStatus.BAD_REQUEST,
                                "VALIDATION_FAILED",
                                "Request validation failed",
                                request);
        }

        private ResponseEntity<ApiErrorResponse> internalError(HttpServletRequest request) {

                return buildResponse(
                                HttpStatus.INTERNAL_SERVER_ERROR,
                                "INTERNAL_ERROR",
                                INTERNAL_ERROR_MESSAGE,
                                request);
        }

        private ResponseEntity<ApiErrorResponse> buildResponse(

                        HttpStatusCode status,

                        String code,

                        String message,

                        HttpServletRequest request

        ) {

                return buildResponse(
                                status,
                                code,
                                message,
                                request,
                                new HttpHeaders());
        }

        private ResponseEntity<ApiErrorResponse> buildResponse(

                        HttpStatusCode status,

                        String code,

                        String message,

                        HttpServletRequest request,

                        HttpHeaders headers

        ) {

                AuditContext.errorCode(request, code);

                ApiErrorResponse response = new ApiErrorResponse(
                                clock.instant(),
                                status.value(),
                                code,
                                message,
                                resolveSafePath(request));

                headers.setCacheControl("no-store");

                return ResponseEntity
                                .status(status)
                                .headers(headers)
                                .body(response);
        }

        // ==========================================
        // Safe request path resolution
        // ==========================================

        private String resolveSafePath(
                        HttpServletRequest request) {

                if (request == null) {

                        return "/";
                }

                // Prefer the server-defined route template.
                // Never reflect arbitrary request URI values
                // directly into the public response.

                Object routePattern = request.getAttribute(
                                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);

                if (routePattern == null) {

                        return "/";
                }

                String path = routePattern.toString();

                // Generic resource fallback patterns are not
                // useful public API route identifiers.

                if (path.contains("*")) {

                        return "/";
                }

                if (path.length() > MAX_PATH_LENGTH

                                || path.isBlank()

                                || !path.startsWith("/")

                                || path.startsWith("//")

                                || path.contains("?")

                                || path.contains("#")

                                || path.codePoints().anyMatch(
                                                Character::isISOControl)) {

                        return "/";
                }

                return path;
        }
}
