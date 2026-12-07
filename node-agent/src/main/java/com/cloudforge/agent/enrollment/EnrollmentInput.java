package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.security.SecretFormatValidator;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Encapsulates the temporary enrollment token used
 * during initial node registration.
 *
 * The token must never be persisted or included
 * in ordinary application diagnostics.
 */
public final class EnrollmentInput {

    public static final String ENVIRONMENT_VARIABLE =
            "CLOUDFORGE_ENROLLMENT_TOKEN";

    private final String enrollmentToken;

    public EnrollmentInput(String enrollmentToken) {

        SecretFormatValidator.requireValid(
                enrollmentToken
        );

        this.enrollmentToken = enrollmentToken;
    }

    // ==========================================
    // Environment input
    // ==========================================

    public static Optional<EnrollmentInput> fromEnvironment() {

        return fromEnvironment(System.getenv());
    }

    public static Optional<EnrollmentInput> fromEnvironment(
            Map<String, String> environment
    ) {

        Objects.requireNonNull(
                environment,
                "Environment is required"
        );

        if (!environment.containsKey(
                ENVIRONMENT_VARIABLE
        )) {

            return Optional.empty();
        }

        String rawToken =
                environment.get(ENVIRONMENT_VARIABLE);

        return Optional.of(
                new EnrollmentInput(rawToken)
        );
    }

    // ==========================================
    // Explicit secret access
    // ==========================================

    public String enrollmentToken() {

        return enrollmentToken;
    }

    // ==========================================
    // Safe diagnostic representation
    // ==========================================

    @Override
    public String toString() {

        return "EnrollmentInput[enrollmentToken=REDACTED]";
    }
}