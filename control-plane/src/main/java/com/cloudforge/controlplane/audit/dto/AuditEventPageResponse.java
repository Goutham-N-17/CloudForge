package com.cloudforge.controlplane.audit.dto;

import java.util.List;
import java.util.UUID;

/**
 * Audit events from the newest.
 *
 * @param nextBefore value of the before parameter for the next
 *                   page, or null on the last page
 */
public record AuditEventPageResponse(
        List<AuditEventResponse> events,
        UUID nextBefore
) {

    public AuditEventPageResponse {
        events = List.copyOf(events);
    }
}
