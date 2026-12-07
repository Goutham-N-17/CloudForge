package com.cloudforge.agent.dto;

import com.cloudforge.agent.security.SecretFormatValidator;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Registration response received from the Control Plane.
 *
 * Validates the initial node identity and issued credential
 * before they can be used by the Agent.
 *
 * The credential is accepted during JSON deserialization
 * but excluded from ordinary JSON serialization and
 * diagnostic output.
 */
public record AgentRegistrationResponse(

        UUID nodeId,

        String nodeName,

        NodeStatus status,

        long registrationEpoch,

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        String credential,

        int heartbeatIntervalSeconds,

        Instant registeredAt

) {

    private static final int MAX_NODE_NAME_LENGTH = 128;

    private static final long INITIAL_REGISTRATION_EPOCH = 1L;

    // ==========================================
    // Canonical constructor
    // ==========================================

    public AgentRegistrationResponse {

        if (nodeId == null) {

            throw new IllegalArgumentException(
                    "Node ID is required"
            );
        }

        validateNodeName(nodeName);

        if (status != NodeStatus.REGISTERING) {

            throw new IllegalArgumentException(
                    "Initial node status must be REGISTERING"
            );
        }

        if (registrationEpoch
                != INITIAL_REGISTRATION_EPOCH) {

            throw new IllegalArgumentException(
                    "Initial registration epoch must be 1"
            );
        }

        SecretFormatValidator.requireValid(
                credential
        );

        if (heartbeatIntervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Heartbeat interval must be positive"
            );
        }

        if (registeredAt == null) {

            throw new IllegalArgumentException(
                    "Registration timestamp is required"
            );
        }
    }

    // ==========================================
    // Node name validation
    // ==========================================

    private static void validateNodeName(
            String nodeName
    ) {

        if (nodeName == null
                || nodeName.isBlank()
                || nodeName.length() > MAX_NODE_NAME_LENGTH
                || nodeName.indexOf('\0') >= 0) {

            throw new IllegalArgumentException(
                    "Invalid registered node name"
            );
        }
    }

    // ==========================================
    // Safe diagnostic representation
    // ==========================================

    @Override
    public String toString() {

        return "AgentRegistrationResponse["
                + "nodeId=" + nodeId
                + ", nodeName=REDACTED"
                + ", status=" + status
                + ", registrationEpoch=" + registrationEpoch
                + ", credential=REDACTED"
                + ", heartbeatIntervalSeconds="
                + heartbeatIntervalSeconds
                + ", registeredAt=" + registeredAt
                + "]";
    }
}