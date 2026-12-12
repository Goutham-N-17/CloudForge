package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.node.entity.Node;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Validates execution identity, command ownership, registration
 * fencing and execution lease authorization for result reporting.
 *
 * <p>The caller must provide current entities obtained while
 * holding the appropriate transactional database locks.</p>
 *
 * <p>Authorization applies to both new submissions and
 * idempotent replays. Temporal eligibility for a new result
 * is intentionally validated separately.</p>
 *
 * <p>This policy does not modify persistent entities, acquire
 * database locks or perform lifecycle transitions.</p>
 */
@Component
public final class CommandResultAuthorizationPolicy {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandLeaseTokenService leaseTokenService;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandResultAuthorizationPolicy(
            CommandLeaseTokenService leaseTokenService
    ) {

        this.leaseTokenService =
                Objects.requireNonNull(
                        leaseTokenService,
                        "Command lease token service is required"
                );
    }

    // ========================================================
    // C. Execution authorization
    // ========================================================

    /**
     * Validates authorization for a new result submission
     * or a replay of an existing terminal result.
     *
     * <p>Successful authorization alone does not establish
     * that a new result is eligible for persistence.</p>
     */
    public void validateAuthorization(
            Node node,
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                node,
                "Authenticated node is required"
        );

        Objects.requireNonNull(
                command,
                "Command is required"
        );

        Objects.requireNonNull(
                attempt,
                "Command attempt is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        validateCommandOwnership(
                node,
                command
        );

        validateAttemptIdentity(
                command,
                attempt,
                request
        );

        validateLeaseToken(
                attempt,
                request
        );

        validateRegistrationEpoch(
                node,
                attempt,
                request
        );

        validateCurrentAttempt(
                command,
                attempt
        );
    }

    // ========================================================
    // D. Command ownership
    // ========================================================

    private static void validateCommandOwnership(
            Node node,
            Command command
    ) {

        if (!node.getId().equals(
                command.getNodeId()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .COMMAND_OWNERSHIP_MISMATCH
            );
        }
    }

    // ========================================================
    // E. Attempt identity
    // ========================================================

    private static void validateAttemptIdentity(
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        if (!command.getId().equals(
                attempt.getCommandId()
        ) || !request.attemptId().equals(
                attempt.getId()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_NOT_FOUND
            );
        }
    }

    // ========================================================
    // F. Execution lease authorization
    // ========================================================

    private void validateLeaseToken(
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        boolean authorized =
                leaseTokenService.matches(
                        request.leaseToken(),
                        attempt.getLeaseTokenHash()
                );

        if (!authorized) {

            throw rejected(
                    CommandResultRejectionReason
                            .INVALID_LEASE_TOKEN
            );
        }
    }

    // ========================================================
    // G. Registration epoch fencing
    // ========================================================

    private static void validateRegistrationEpoch(
            Node node,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        long currentEpoch =
                node.getRegistrationEpoch();

        if (request.registrationEpoch()
                != currentEpoch) {

            throw rejected(
                    CommandResultRejectionReason
                            .REGISTRATION_EPOCH_MISMATCH
            );
        }

        if (!attempt.matchesRegistrationEpoch(
                currentEpoch
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_EPOCH_MISMATCH
            );
        }
    }

    // ========================================================
    // H. Current attempt validation
    // ========================================================

    private static void validateCurrentAttempt(
            Command command,
            CommandAttempt attempt
    ) {

        if (attempt.getAttemptNumber()
                != command.getAttemptCount()) {

            throw rejected(
                    CommandResultRejectionReason
                            .STALE_ATTEMPT
            );
        }
    }

    // ========================================================
    // I. New result eligibility
    // ========================================================

    /**
     * Validates whether a new execution result can be accepted
     * at the supplied server-side completion timestamp.
     *
     * <p>The caller must first complete execution authorization.
     * This method must not be used to validate an already
     * persisted idempotent replay.</p>
     */
    public void validateNewResultEligibility(
            Command command,
            CommandAttempt attempt,
            Instant now
    ) {

        Objects.requireNonNull(
                command,
                "Command is required"
        );

        Objects.requireNonNull(
                attempt,
                "Command attempt is required"
        );

        Objects.requireNonNull(
                now,
                "Server completion time is required"
        );

        Instant completionTime =
                now.truncatedTo(
                        ChronoUnit.MICROS
                );

        validateLifecycleState(
                command,
                attempt
        );

        validateCompletionTime(
                command,
                attempt,
                completionTime
        );

        validateExpiration(
                command,
                attempt,
                completionTime
        );
    }

    // ========================================================
    // J. Lifecycle state validation
    // ========================================================

    private static void validateLifecycleState(
            Command command,
            CommandAttempt attempt
    ) {

        if (command.getStatus()
                != CommandStatus.CLAIMED) {

            throw rejected(
                    CommandResultRejectionReason
                            .COMMAND_NOT_CLAIMED
            );
        }

        if (attempt.getStatus()
                != CommandAttemptStatus.CLAIMED) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_NOT_CLAIMED
            );
        }
    }

    // ========================================================
    // K. Completion timestamp validation
    // ========================================================

    private static void validateCompletionTime(
            Command command,
            CommandAttempt attempt,
            Instant completionTime
    ) {

        if (completionTime.isBefore(
                attempt.getClaimedAt()
        ) || completionTime.isBefore(
                command.getUpdatedAt()
        ) || completionTime.isBefore(
                attempt.getUpdatedAt()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .INVALID_COMPLETION_TIME
            );
        }
    }

    // ========================================================
    // L. Command and lease expiration
    // ========================================================

    private static void validateExpiration(
            Command command,
            CommandAttempt attempt,
            Instant completionTime
    ) {

        if (command.isExpiredAt(
                completionTime
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .COMMAND_EXPIRED
            );
        }

        if (attempt.isLeaseExpiredAt(
                completionTime
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .LEASE_EXPIRED
            );
        }
    }

    // ========================================================
    // M. Sanitized domain rejection
    // ========================================================

    private static CommandResultRejectedException rejected(
            CommandResultRejectionReason reason
    ) {

        return new CommandResultRejectedException(
                reason
        );
    }
}