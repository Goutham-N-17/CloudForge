package com.cloudforge.controlplane.command.domain;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.node.entity.Node;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Carries the managed entities required for lease recovery.
 *
 * The calling transaction must retain the database locks
 * until all lifecycle modifications have been committed.
 *
 * This record is an internal transactional context and
 * must not be exposed through an external API.
 */
public record CommandRecoveryContext(

        Node node,

        Command command,

        CommandAttempt attempt,

        Instant recoveryTime

) {

    public CommandRecoveryContext {

        Objects.requireNonNull(node, "Recovery node is required");

        Objects.requireNonNull(command, "Recovery command is required");

        Objects.requireNonNull(attempt, "Recovery attempt is required");

        recoveryTime = Objects.requireNonNull(
                recoveryTime,
                "Recovery timestamp is required"
        ).truncatedTo(ChronoUnit.MICROS);

        if (!node.getId().equals(command.getNodeId())) {

            throw new IllegalArgumentException(
                    "Recovery command ownership mismatch"
            );
        }

        if (!command.getId().equals(attempt.getCommandId())) {

            throw new IllegalArgumentException(
                    "Recovery attempt ownership mismatch"
            );
        }
    }

    /**
     * Avoid exposing managed entity contents through
     * an automatically generated record representation.
     */
    @Override
    public String toString() {

        return "CommandRecoveryContext["
                + "nodeId=" + node.getId()
                + ", commandId=" + command.getId()
                + ", attemptId=" + attempt.getId()
                + ", recoveryTime=" + recoveryTime
                + "]";
    }
}