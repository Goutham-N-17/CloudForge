package com.cloudforge.agent.dto;

import com.cloudforge.common.enums.NodeStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AgentHeartbeatResponse(

        UUID nodeId,

        long registrationEpoch,

        long acceptedSequence,

        NodeStatus status,

        boolean reconciliationRequired,

        int heartbeatIntervalSeconds,

        Instant serverTime

) {

    public AgentHeartbeatResponse {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                status,
                "Node status is required"
        );

        Objects.requireNonNull(
                serverTime,
                "Server timestamp is required"
        );

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (acceptedSequence <= 0) {
            throw new IllegalArgumentException(
                    "Accepted sequence must be positive"
            );
        }

        if (status != NodeStatus.READY
                && status != NodeStatus.DRAINING) {

            throw new IllegalArgumentException(
                    "Unexpected heartbeat response status"
            );
        }

        if (heartbeatIntervalSeconds <= 0) {
            throw new IllegalArgumentException(
                    "Heartbeat interval must be positive"
            );
        }
    }
}