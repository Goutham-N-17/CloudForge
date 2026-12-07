package com.cloudforge.agent.enrollment;

import java.io.IOException;
import java.io.Serial;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Represents a classified registration failure.
 *
 * Diagnostic messages are derived exclusively
 * from predefined failure reasons and optional
 * numeric HTTP status codes.
 *
 * Raw response contents, enrollment tokens,
 * credentials and underlying transport exceptions
 * must not be supplied as diagnostic messages.
 */
public final class RegistrationException
        extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final RegistrationFailureReason reason;

    private final Integer httpStatusCode;

    // ==========================================
    // Constructor without HTTP status
    // ==========================================

    public RegistrationException(
            RegistrationFailureReason reason
    ) {

        this(reason, null);
    }

    // ==========================================
    // Constructor with optional HTTP status
    // ==========================================

    public RegistrationException(
            RegistrationFailureReason reason,
            Integer httpStatusCode
    ) {

        super(
                buildSafeMessage(
                        reason,
                        httpStatusCode
                ),
                null
        );

        this.reason = reason;

        this.httpStatusCode = httpStatusCode;
    }

    // ==========================================
    // Failure reason
    // ==========================================

    public RegistrationFailureReason reason() {

        return reason;
    }

    // ==========================================
    // Registration outcome
    // ==========================================

    public RegistrationOutcome outcome() {

        return reason.outcome();
    }

    // ==========================================
    // Optional HTTP status
    // ==========================================

    public OptionalInt httpStatusCode() {

        if (httpStatusCode == null) {

            return OptionalInt.empty();
        }

        return OptionalInt.of(httpStatusCode);
    }

    // ==========================================
    // Sanitized diagnostic construction
    // ==========================================

    private static String buildSafeMessage(
            RegistrationFailureReason reason,
            Integer httpStatusCode
    ) {

        Objects.requireNonNull(
                reason,
                "Registration failure reason is required"
        );

        if (httpStatusCode == null) {

            return reason.safeMessage();
        }

        if (httpStatusCode < 100
                || httpStatusCode > 599) {

            throw new IllegalArgumentException(
                    "Invalid registration HTTP status code"
            );
        }

        return reason.safeMessage()

                + " (HTTP "

                + httpStatusCode

                + ")";
    }
}