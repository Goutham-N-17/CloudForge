package com.cloudforge.agent.identity;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.security.SecretFormatValidator;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable representation of an enrolled Agent.
 *
 * The credential is sensitive and must only be
 * persisted through the secure credential store.
 */
public record AgentIdentity(

        int schemaVersion,

        URI controlPlaneUrl,

        UUID nodeId,

        String nodeName,

        long registrationEpoch,

        String credential,

        int heartbeatIntervalSeconds,

        Instant registeredAt

) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public AgentIdentity {

        if (schemaVersion != CURRENT_SCHEMA_VERSION) {

            throw new IllegalArgumentException(
                    "Unsupported Agent identity schema version"
            );
        }

        Objects.requireNonNull(
                controlPlaneUrl,
                "Control Plane URL is required"
        );

        // Reuse the existing Control Plane URL policy.

        controlPlaneUrl = new AgentConfig(
                controlPlaneUrl,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10)
        ).controlPlaneUrl();

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        if (nodeName == null
                || nodeName.isBlank()
                || nodeName.length() > 128
                || nodeName.indexOf('\0') >= 0
                || !nodeName.equals(nodeName.strip())) {

            throw new IllegalArgumentException(
                    "Invalid Agent identity node name"
            );
        }

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Invalid registration epoch"
            );
        }

        SecretFormatValidator.requireValid(credential);

        if (heartbeatIntervalSeconds <= 0) {

            throw new IllegalArgumentException(
                    "Invalid heartbeat interval"
            );
        }

        Objects.requireNonNull(
                registeredAt,
                "Registration timestamp is required"
        );
    }

    /**
     * Converts a validated registration response
     * into a persistent Agent identity.
     */
    public static AgentIdentity fromRegistration(
            URI controlPlaneUrl,
            AgentRegistrationResponse response
    ) {

        Objects.requireNonNull(
                response,
                "Registration response is required"
        );

        return new AgentIdentity(

                CURRENT_SCHEMA_VERSION,

                controlPlaneUrl,

                response.nodeId(),

                response.nodeName(),

                response.registrationEpoch(),

                response.credential(),

                response.heartbeatIntervalSeconds(),

                response.registeredAt()
        );
    }

    /**
     * Checks whether this identity belongs to
     * the configured Control Plane.
     */
    public boolean matchesControlPlane(
            URI configuredUrl
    ) {

        URI normalized = new AgentConfig(
                configuredUrl,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10)
        ).controlPlaneUrl();

        return controlPlaneUrl.equals(normalized);
    }

    /**
     * Checks configured node identity.
     *
     * A missing configured node name is permitted
     * when reusing an existing identity.
     */
    public boolean matchesNodeName(
            String configuredNodeName
    ) {

        if (configuredNodeName == null) {

            return true;
        }

        return nodeName.equals(
                configuredNodeName.strip()
        );
    }

    @Override
    public String toString() {

        return "AgentIdentity["

                + "schemaVersion=" + schemaVersion

                + ", controlPlaneUrl=REDACTED"

                + ", nodeId=" + nodeId

                + ", nodeName=REDACTED"

                + ", registrationEpoch=" + registrationEpoch

                + ", credential=REDACTED"

                + ", heartbeatIntervalSeconds="
                + heartbeatIntervalSeconds

                + ", registeredAt=" + registeredAt

                + "]";
    }
}