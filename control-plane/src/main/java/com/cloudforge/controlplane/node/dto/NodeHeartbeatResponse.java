
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.common.enums.NodeStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NodeHeartbeatResponse(

        UUID nodeId,

        long registrationEpoch,

        long acceptedSequence,

        NodeStatus status,

        boolean reconciliationRequired,

        int heartbeatIntervalSeconds,

        Instant serverTime

) {

    public NodeHeartbeatResponse {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (acceptedSequence <= 0) {

            throw new IllegalArgumentException(
                    "Accepted heartbeat sequence must be positive"
            );
        }

        Objects.requireNonNull(
                status,
                "Node status is required"
        );

        if (status == NodeStatus.DISABLED
                || status == NodeStatus.REMOVED) {

            throw new IllegalArgumentException(
                    "Node status does not permit heartbeat acceptance"
            );
        }

        if (heartbeatIntervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Heartbeat interval must be positive"
            );
        }

        Objects.requireNonNull(
                serverTime,
                "Server timestamp is required"
        );
    }
}
