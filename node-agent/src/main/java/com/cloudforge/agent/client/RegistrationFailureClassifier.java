package com.cloudforge.agent.client;

import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.enrollment.RegistrationFailureReason;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.Objects;

/**
 * Translates registration HTTP failures into
 * sanitized, machine-readable exceptions.
 *
 * Classification does not authorize automatic
 * registration retries.
 */
final class RegistrationFailureClassifier {

    private static final int HTTP_CREATED = 201;

    private RegistrationFailureClassifier() {
    }

    // ==========================================
    // Registration HTTP status validation
    // ==========================================

    static void requireCreated(int statusCode)
            throws RegistrationException {

        if (statusCode == HTTP_CREATED) {
            return;
        }

        if (statusCode < 100 || statusCode > 599) {

            throw new RegistrationException(
                    RegistrationFailureReason
                            .UNEXPECTED_HTTP_STATUS
            );
        }

        RegistrationFailureReason reason =
                switch (statusCode) {

                    case 400 ->
                            RegistrationFailureReason
                                    .REQUEST_REJECTED;

                    case 401 ->
                            RegistrationFailureReason
                                    .ENROLLMENT_TOKEN_REJECTED;

                    case 409 ->
                            RegistrationFailureReason
                                    .NODE_NAME_CONFLICT;

                    default ->
                            classifyOtherStatus(statusCode);
                };

        throw new RegistrationException(
                reason,
                statusCode
        );
    }

    // ==========================================
    // Remaining HTTP status categories
    // ==========================================

    private static RegistrationFailureReason
            classifyOtherStatus(int statusCode) {

        if (statusCode >= 300
                && statusCode <= 399) {

            return RegistrationFailureReason
                    .UNEXPECTED_REDIRECT;
        }

        if (statusCode >= 500
                && statusCode <= 599) {

            return RegistrationFailureReason
                    .SERVER_ERROR;
        }

        return RegistrationFailureReason
                .UNEXPECTED_HTTP_STATUS;
    }

    // ==========================================
    // Transport failure classification
    // ==========================================

    static RegistrationException transportFailure(
            IOException failure
    ) {

        Objects.requireNonNull(
                failure,
                "Transport failure is required"
        );

        if (failure instanceof HttpTimeoutException) {

            return new RegistrationException(
                    RegistrationFailureReason
                            .EXECUTION_TIMEOUT
            );
        }

        return new RegistrationException(
                RegistrationFailureReason
                        .TRANSPORT_FAILURE
        );
    }

    // ==========================================
    // Local request preparation failure
    // ==========================================

    static RegistrationException
            requestPreparationFailed() {

        return new RegistrationException(
                RegistrationFailureReason
                        .REQUEST_PREPARATION_FAILED
        );
    }

    // ==========================================
    // Invalid response content type
    // ==========================================

    static RegistrationException invalidContentType() {

        return new RegistrationException(
                RegistrationFailureReason
                        .INVALID_CONTENT_TYPE,

                HTTP_CREATED
        );
    }

    // ==========================================
    // Invalid registration response
    // ==========================================

    static RegistrationException invalidResponse() {

        return new RegistrationException(
                RegistrationFailureReason
                        .INVALID_RESPONSE,

                HTTP_CREATED
        );
    }

    // ==========================================
    // Registration response node name mismatch
    // ==========================================

    static RegistrationException nodeNameMismatch() {

        return new RegistrationException(
                RegistrationFailureReason
                        .NODE_NAME_MISMATCH,

                HTTP_CREATED
        );
    }
}