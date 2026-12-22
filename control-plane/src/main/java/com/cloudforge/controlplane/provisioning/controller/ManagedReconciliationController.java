package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.dto.ManagedReconciliationResponse;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseReconciliationService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reconciliation of all managed databases, for the operator only
 * (OperatorAccessConfiguration). It only reports.
 */
@RestController
@RequestMapping(
        value = "/api/v1/provisioning",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class ManagedReconciliationController {

    private final ManagedDatabaseReconciliationService reconciliation;

    public ManagedReconciliationController(
            ManagedDatabaseReconciliationService reconciliation
    ) {
        this.reconciliation = reconciliation;
    }

    @GetMapping("/reconciliation")
    public ResponseEntity<ManagedReconciliationResponse> report() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(reconciliation.report());
    }
}
