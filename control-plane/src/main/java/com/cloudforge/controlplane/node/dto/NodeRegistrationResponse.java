
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.common.enums.NodeStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record NodeRegistrationResponse(

        UUID nodeId,

        String nodeName,

        NodeStatus status,

        long registrationEpoch,

        String credential,

        int heartbeatIntervalSeconds,

        Instant registeredAt

) {

    private static final Pattern CREDENTIAL_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]"
            );


    public NodeRegistrationResponse {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                nodeName,
                "Node name is required"
        );

        if (nodeName.isBlank()
                || nodeName.length() > 128) {

            throw new IllegalArgumentException(
                    "Invalid node name"
            );
        }

        Objects.requireNonNull(
                status,
                "Node status is required"
        );

        if (status != NodeStatus.REGISTERING) {

            throw new IllegalArgumentException(
                    "Initial node status must be REGISTERING"
            );
        }

        if (registrationEpoch != 1) {

            throw new IllegalArgumentException(
                    "Initial registration epoch must be 1"
            );
        }

        Objects.requireNonNull(
                credential,
                "Node credential is required"
        );

        if (!CREDENTIAL_PATTERN.matcher(
                credential
        ).matches()) {

            throw new IllegalArgumentException(
                    "Invalid node credential format"
            );
        }

        if (heartbeatIntervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Heartbeat interval must be positive"
            );
        }

        Objects.requireNonNull(
                registeredAt,
                "Registration timestamp is required"
        );
    }


    @Override
    public String toString() {

        return "NodeRegistrationResponse["
                + "nodeId=" + nodeId
                + ", status=" + status
                + ", registrationEpoch=" + registrationEpoch
                + ", credential=REDACTED"
                + ", heartbeatIntervalSeconds="
                + heartbeatIntervalSeconds
                + ", registeredAt=" + registeredAt
                + "]";
    }
}
