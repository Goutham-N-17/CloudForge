package com.cloudforge.controlplane.deployment.dto;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What happened to a deployment, newest first: the releases of
 * its application, its commands and the container states the
 * Agent reported.
 */
public record DeploymentActivityResponse(
        UUID deploymentId,
        List<Entry> entries
) {

    public DeploymentActivityResponse {
        entries = List.copyOf(entries);
    }

    public enum Kind {
        RELEASE,
        COMMAND,
        STATE
    }

    /**
     * One entry. Only the fields of its kind are set: a RELEASE
     * has releaseNumber and image; a COMMAND has the command
     * fields, with the error code of its last attempt; a STATE has
     * observedState, source and exitCode.
     */
    public record Entry(
            Kind kind,
            Instant occurredAt,
            Integer releaseNumber,
            String image,
            UUID commandId,
            CommandType commandType,
            CommandStatus commandStatus,
            Integer attempts,
            String errorCode,
            Instant completedAt,
            WorkloadState observedState,
            WorkloadEventSource source,
            Integer exitCode
    ) {

        public static Entry release(
                Instant occurredAt,
                int releaseNumber,
                String image
        ) {
            return new Entry(
                    Kind.RELEASE, occurredAt, releaseNumber, image,
                    null, null, null, null, null, null,
                    null, null, null
            );
        }

        public static Entry command(
                Instant occurredAt,
                UUID commandId,
                CommandType type,
                CommandStatus status,
                int attempts,
                String errorCode,
                Instant completedAt
        ) {
            return new Entry(
                    Kind.COMMAND, occurredAt, null, null,
                    commandId, type, status, attempts, errorCode,
                    completedAt, null, null, null
            );
        }

        public static Entry state(
                Instant occurredAt,
                WorkloadState observedState,
                WorkloadEventSource source,
                Integer exitCode
        ) {
            return new Entry(
                    Kind.STATE, occurredAt, null, null,
                    null, null, null, null, null, null,
                    observedState, source, exitCode
            );
        }
    }
}
