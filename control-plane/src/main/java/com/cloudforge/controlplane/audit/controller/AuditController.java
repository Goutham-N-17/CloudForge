package com.cloudforge.controlplane.audit.controller;

import com.cloudforge.controlplane.audit.dto.AuditEventPageResponse;
import com.cloudforge.controlplane.audit.service.AuditService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Audit events for the operator.
 *
 * OperatorAccessConfiguration requires the operator token for
 * every path of this controller.
 */
@RestController
@RequestMapping(
        value = "/api/v1/audit/events",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class AuditController {

    private final AuditService audit;

    public AuditController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    public ResponseEntity<AuditEventPageResponse> list(
            @RequestParam(name = "project", required = false) String project,
            @RequestParam(name = "before", required = false) UUID before,
            @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(audit.page(project, before, limit));
    }
}
