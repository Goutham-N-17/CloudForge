package com.cloudforge.agent.identity;

import java.util.Objects;
import java.util.UUID;

public record HeartbeatSequenceState(

        int schemaVersion,

        UUID nodeId,

        long registrationEpoch,

        long lastReservedSequence

) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public HeartbeatSequenceState {

        if (schemaVersion != CURRENT_SCHEMA_VERSION) {

            throw new IllegalArgumentException(
                    "Unsupported heartbeat sequence schema"
            );
        }

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (lastReservedSequence < 0) {

            throw new IllegalArgumentException(
                    "Heartbeat sequence must be non-negative"
            );
        }
    }

    public static HeartbeatSequenceState initial(
            AgentIdentity identity
    ) {

        Objects.requireNonNull(identity);

        return new HeartbeatSequenceState(
                CURRENT_SCHEMA_VERSION,
                identity.nodeId(),
                identity.registrationEpoch(),
                0
        );
    }

    public boolean matches(AgentIdentity identity) {

        return identity != null

                && nodeId.equals(identity.nodeId())

                && registrationEpoch
                        == identity.registrationEpoch();
    }

    public HeartbeatSequenceState next() {

        if (lastReservedSequence == Long.MAX_VALUE) {

            throw new IllegalStateException(
                    "Heartbeat sequence exhausted"
            );
        }

        return new HeartbeatSequenceState(
                schemaVersion,
                nodeId,
                registrationEpoch,
                Math.incrementExact(lastReservedSequence)
        );
    }
}