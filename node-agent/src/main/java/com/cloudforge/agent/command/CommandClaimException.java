package com.cloudforge.agent.command;

import java.io.IOException;
import java.io.Serial;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Sanitized failure encountered while requesting
 * a command execution assignment.
 *
 * Does not retain response bodies, raw credentials,
 * execution lease tokens or underlying parser
 * exception details.
 */
public final class CommandClaimException
        extends IOException {

    // ========================================================
    // A. Serialization version
    // ========================================================

    @Serial
    private static final long serialVersionUID = 1L;

    // ========================================================
    // B. Failure information
    // ========================================================

    private final CommandClaimFailureReason reason;

    private final Integer httpStatus;

    // ========================================================
    // C. Constructors
    // ========================================================

    public CommandClaimException(
            CommandClaimFailureReason reason
    ) {

        this(reason, null);
    }

    public CommandClaimException(
            CommandClaimFailureReason reason,
            Integer httpStatus
    ) {

        super(
                "Command claim failed: "
                        + Objects.requireNonNull(
                                reason,
                                "Claim failure reason is required"
                        ).name()
        );

        if (httpStatus != null
                && (httpStatus < 100
                    || httpStatus > 599)) {

            throw new IllegalArgumentException(
                    "Invalid HTTP status"
            );
        }

        this.reason = reason;

        this.httpStatus = httpStatus;
    }

    // ========================================================
    // D. Failure classification
    // ========================================================

    public CommandClaimFailureReason reason() {

        return reason;
    }

    /**
     * Indicates whether the server might have committed
     * an allocation despite the observed failure.
     *
     * An uncertain outcome must not be interpreted
     * as proof of successful or failed allocation.
     */
    public boolean isAllocationOutcomeUncertain() {

        return reason.isAllocationOutcomeUncertain();
    }

    // ========================================================
    // E. Optional HTTP status
    // ========================================================

    public OptionalInt httpStatus() {

        return httpStatus == null

                ? OptionalInt.empty()

                : OptionalInt.of(httpStatus);
    }
}