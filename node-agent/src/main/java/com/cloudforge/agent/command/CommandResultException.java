package com.cloudforge.agent.command;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Represents a classified failure encountered while
 * submitting a command execution result.
 *
 * The exception contains only sanitized failure metadata.
 * Raw request bodies, response bodies, credentials,
 * lease tokens and underlying exception causes are
 * intentionally excluded.
 *
 * Submission uncertainty does not establish whether
 * an earlier submission succeeded and does not authorize
 * command reexecution or automatic retries.
 */
public final class CommandResultException
        extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    // ========================================================
    // A. Failure metadata
    // ========================================================

    private final CommandResultFailureReason reason;

    private final Integer httpStatus;

    // ========================================================
    // B. Constructors
    // ========================================================

    /**
     * Constructs a failure without an observed HTTP status.
     */
    public CommandResultException(
            CommandResultFailureReason reason
    ) {

        this(reason, null);
    }

    /**
     * Constructs a failure with optional HTTP status metadata.
     */
    public CommandResultException(
            CommandResultFailureReason reason,
            Integer httpStatus
    ) {

        super(buildMessage(reason), null);

        validateHttpStatus(httpStatus);

        this.reason = reason;

        this.httpStatus = httpStatus;
    }

    // ========================================================
    // C. Sanitized message construction
    // ========================================================

    private static String buildMessage(
            CommandResultFailureReason reason
    ) {

        Objects.requireNonNull(
                reason,
                "Command result failure reason is required"
        );

        return "Command result submission failed: "
                + reason.name();
    }

    // ========================================================
    // D. HTTP status validation
    // ========================================================

    private static void validateHttpStatus(
            Integer httpStatus
    ) {

        if (httpStatus == null) {
            return;
        }

        if (httpStatus < 100 || httpStatus > 599) {

            throw new IllegalArgumentException(
                    "Invalid HTTP status code"
            );
        }
    }

    // ========================================================
    // E. Failure metadata accessors
    // ========================================================

    public CommandResultFailureReason reason() {

        return reason;
    }

    public OptionalInt httpStatus() {

        return httpStatus == null
                ? OptionalInt.empty()
                : OptionalInt.of(httpStatus);
    }

    // ========================================================
    // F. Submission uncertainty
    // ========================================================

    /**
     * Returns whether the current submission may have
     * been accepted despite the observed failure.
     */
    public boolean isSubmissionOutcomeUncertain() {

        return reason.isSubmissionOutcomeUncertain();
    }
}