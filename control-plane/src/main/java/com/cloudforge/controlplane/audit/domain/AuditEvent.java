package com.cloudforge.controlplane.audit.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One audited request. It holds identifiers and codes only: never a
 * token, a password, a body or a message.
 *
 * @param actorId ID of the project token, null for the operator
 * @param resourceId database or token concerned, null if unknown
 * @param reason error code of the answer, null for a success
 */
public record AuditEvent(
        UUID id,
        Instant occurredAt,
        String requestId,
        AuditActorType actorType,
        UUID actorId,
        String project,
        AuditAction action,
        UUID resourceId,
        AuditOutcome outcome,
        String reason
) {

    public AuditEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(actorType, "actorType");
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(outcome, "outcome");

        if ((actorType == AuditActorType.OPERATOR) != (actorId == null)) {
            throw new IllegalArgumentException(
                    "Only a project token has an actor ID"
            );
        }
        if ((outcome == AuditOutcome.SUCCEEDED) != (reason == null)) {
            throw new IllegalArgumentException(
                    "Only an unsuccessful request has a reason"
            );
        }
    }
}
