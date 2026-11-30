
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.common.enums.NodeStatus;

import java.util.Objects;
import java.util.UUID;

/**
 * Represents the verified identity of an authenticated
 * CloudForge Node Agent.
 *
 * Contains no raw credentials or credential hashes.
 *
 * The lifecycle status and registration epoch represent
 * the state observed during authentication.
 */
public record AuthenticatedNode(

        UUID nodeId,

        UUID credentialId,

        NodeStatus status,

        long registrationEpoch

) {

    public AuthenticatedNode {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                credentialId,
                "Credential ID is required"
        );

        Objects.requireNonNull(
                status,
                "Node status is required"
        );

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (status == NodeStatus.DISABLED
                || status == NodeStatus.REMOVED) {

            throw new IllegalArgumentException(
                    "Node status does not permit authentication"
            );
        }
    }
}
