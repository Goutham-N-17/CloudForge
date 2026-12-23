package com.cloudforge.controlplane.audit.dto;

import com.cloudforge.controlplane.audit.domain.AuditAction;
import com.cloudforge.controlplane.audit.domain.AuditActorType;
import com.cloudforge.controlplane.audit.domain.AuditOutcome;

import java.time.Instant;
import java.util.UUID;

/**
 * One stored audit event.
 */
public record AuditEventResponse(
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
}
