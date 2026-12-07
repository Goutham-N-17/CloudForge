package com.cloudforge.agent.enrollment;

/**
 * Machine-readable classification of a failed
 * registration attempt.
 *
 * Each reason defines a conservative outcome
 * classification and a sanitized diagnostic.
 */
public enum RegistrationFailureReason {

    REQUEST_PREPARATION_FAILED(
            RegistrationOutcome.NOT_SUBMITTED,
            "Registration request could not be prepared"
    ),

    REQUEST_REJECTED(
            RegistrationOutcome.REJECTED,
            "Control Plane rejected the registration request"
    ),

    ENROLLMENT_TOKEN_REJECTED(
            RegistrationOutcome.REJECTED,
            "Control Plane rejected the enrollment token"
    ),

    NODE_NAME_CONFLICT(
            RegistrationOutcome.REJECTED,
            "Control Plane reported a node name conflict"
    ),

    UNEXPECTED_REDIRECT(
            RegistrationOutcome.UNKNOWN,
            "Unexpected registration redirect"
    ),

    UNEXPECTED_HTTP_STATUS(
            RegistrationOutcome.UNKNOWN,
            "Unexpected registration HTTP status"
    ),

    SERVER_ERROR(
            RegistrationOutcome.UNKNOWN,
            "Control Plane registration server error"
    ),

    TRANSPORT_FAILURE(
            RegistrationOutcome.UNKNOWN,
            "Registration HTTP exchange failed"
    ),

    EXECUTION_TIMEOUT(
            RegistrationOutcome.UNKNOWN,
            "Registration HTTP exchange timed out"
    ),

    INVALID_CONTENT_TYPE(
            RegistrationOutcome.UNKNOWN,
            "Invalid registration response content type"
    ),

    INVALID_RESPONSE(
            RegistrationOutcome.UNKNOWN,
            "Invalid registration response"
    ),

    NODE_NAME_MISMATCH(
            RegistrationOutcome.UNKNOWN,
            "Registration response node name mismatch"
    );

    private final RegistrationOutcome outcome;

    private final String safeMessage;

    RegistrationFailureReason(
            RegistrationOutcome outcome,
            String safeMessage
    ) {

        this.outcome = outcome;

        this.safeMessage = safeMessage;
    }

    public RegistrationOutcome outcome() {

        return outcome;
    }

    public String safeMessage() {

        return safeMessage;
    }
}