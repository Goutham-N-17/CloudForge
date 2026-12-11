package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.exception.CommandClaimException;
import com.cloudforge.controlplane.command.exception.CommandCreationException;

import com.cloudforge.controlplane.node.entity.Node;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;

/**
 * Validates authenticated node eligibility for
 * command claiming.
 *
 * Reuses the existing command-specific node
 * eligibility policy.
 *
 * Callers must hold the target node's write lock
 * and provide current authenticated node state.
 *
 * This component does not modify persistent state.
 */
@Component
public final class CommandClaimEligibilityPolicy {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandNodeEligibilityPolicy
            commandNodeEligibilityPolicy;

    public CommandClaimEligibilityPolicy(
            CommandNodeEligibilityPolicy
                    commandNodeEligibilityPolicy
    ) {

        this.commandNodeEligibilityPolicy =
                Objects.requireNonNull(
                        commandNodeEligibilityPolicy,
                        "Command node eligibility policy is required"
                );
    }

    // ========================================================
    // B. Authenticated node validation
    // ========================================================

    public void validateIdentity(
            Node node,
            AuthenticatedNode authenticatedNode,
            CommandClaimRequest request
    ) {

        Objects.requireNonNull(
                node,
                "Target node is required"
        );

        Objects.requireNonNull(
                authenticatedNode,
                "Authenticated node is required"
        );

        Objects.requireNonNull(
                request,
                "Command claim request is required"
        );

        // The authenticated identity must belong
        // to the locked target node.

        if (!node.getId().equals(
                authenticatedNode.nodeId()
        )) {

            throw new NodeAccessDeniedException(
                    NodeAccessDeniedException.Reason
                            .NODE_MISMATCH
            );
        }

        // Both the authenticated identity and the
        // submitted request must match the current
        // authoritative registration epoch.

        long currentEpoch =
                node.getRegistrationEpoch();

        if (authenticatedNode.registrationEpoch()
                    != currentEpoch

                || request.registrationEpoch().longValue()
                    != currentEpoch) {

            throw new CommandClaimException(
                    CommandClaimException.Reason
                            .REGISTRATION_EPOCH_MISMATCH
            );
        }
    }

    // ========================================================
    // C. Polling eligibility
    // ========================================================

    /**
     * Validates whether the current node may poll
     * for commands supported by the v1 command engine.
     *
     * NO_OP is currently the only supported type.
     */
    public void validatePollingEligibility(
            Node node,
            Instant now
    ) {

        validateCommandEligibility(
                node,
                CommandType.NO_OP,
                now
        );
    }

    // ========================================================
    // D. Command-specific eligibility
    // ========================================================

    /**
     * Revalidates eligibility for the actual selected
     * command type before allocating an execution attempt.
     */
    public void validateCommandEligibility(
            Node node,
            CommandType commandType,
            Instant now
    ) {

        Objects.requireNonNull(
                node,
                "Target node is required"
        );

        Objects.requireNonNull(
                commandType,
                "Command type is required"
        );

        try {

            commandNodeEligibilityPolicy.validate(
                    node,
                    commandType,
                    now
            );

        } catch (CommandCreationException exception) {

            throw translateEligibilityFailure(
                    exception
            );
        }
    }

    // ========================================================
    // E. Domain exception translation
    // ========================================================

    private RuntimeException translateEligibilityFailure(
            CommandCreationException exception
    ) {

        return switch (exception.getReason()) {

            case NODE_NOT_ELIGIBLE ->
                    new CommandClaimException(
                            CommandClaimException.Reason
                                    .NODE_NOT_ELIGIBLE
                    );

            case NODE_HEARTBEAT_MISSING ->
                    new CommandClaimException(
                            CommandClaimException.Reason
                                    .NODE_HEARTBEAT_MISSING
                    );

            case NODE_HEARTBEAT_STALE ->
                    new CommandClaimException(
                            CommandClaimException.Reason
                                    .NODE_HEARTBEAT_STALE
                    );

            case INVALID_SERVER_TIMESTAMP ->
                    new CommandClaimException(
                            CommandClaimException.Reason
                                    .INVALID_SERVER_TIMESTAMP
                    );

            // Unexpected creation-specific failures
            // must not be silently classified as
            // ordinary claiming eligibility failures.

            default -> exception;
        };
    }
}