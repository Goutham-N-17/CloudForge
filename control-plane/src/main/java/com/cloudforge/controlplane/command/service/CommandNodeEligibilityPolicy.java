package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;

/**
 * Determines whether a target node is eligible
 * for new command creation.
 *
 * This policy does not modify node state.
 * Callers must evaluate it using current node state
 * under the appropriate transactional lock.
 */
@Component
public final class CommandNodeEligibilityPolicy {

    private final NodeHealthPolicy nodeHealthPolicy;

    public CommandNodeEligibilityPolicy(
            NodeHealthPolicy nodeHealthPolicy
    ) {

        this.nodeHealthPolicy = Objects.requireNonNull(
                nodeHealthPolicy,
                "Node health policy is required"
        );
    }

    // ========================================================
    // A. Command-specific eligibility validation
    // ========================================================

    public void validate(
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

        switch (commandType) {

            // Neither starts a container, so both may run while
            // workload reconciliation is still required.
            case NO_OP, WORKLOAD_STOP -> validateHealth(
                    node,
                    now
            );

            case WORKLOAD_START, WORKLOAD_RESTART -> {

                validateHealth(
                        node,
                        now
                );

                if (node.isReconciliationRequired()) {

                    throw new CommandCreationException(
                            CommandCreationException.Reason
                                    .NODE_NOT_ELIGIBLE
                    );
                }
            }
        }
    }

    // ========================================================
    // B. Node health
    // ========================================================

    private void validateHealth(
            Node node,
            Instant now
    ) {

        if (node.getStatus() != NodeStatus.READY) {

            throw new CommandCreationException(
                    CommandCreationException.Reason
                            .NODE_NOT_ELIGIBLE
            );
        }

        if (node.getLastHeartbeatAt() == null) {

            throw new CommandCreationException(
                    CommandCreationException.Reason
                            .NODE_HEARTBEAT_MISSING
            );
        }

        NodeStatus evaluatedStatus =
                evaluateHealth(node, now);

        if (evaluatedStatus != NodeStatus.READY) {

            throw new CommandCreationException(
                    CommandCreationException.Reason
                            .NODE_HEARTBEAT_STALE
            );
        }
    }

    // ========================================================
    // C. Existing node health policy integration
    // ========================================================

    private NodeStatus evaluateHealth(
            Node node,
            Instant now
    ) {

        try {

            return nodeHealthPolicy.evaluateTimeout(
                    node,
                    now
            );

        } catch (NodeLifecycleException exception) {

            if (exception.getReason()
                    == NodeLifecycleException.Reason
                            .INVALID_TIMESTAMP) {

                throw new CommandCreationException(
                        CommandCreationException.Reason
                                .INVALID_SERVER_TIMESTAMP
                );
            }

            throw exception;
        }
    }
}