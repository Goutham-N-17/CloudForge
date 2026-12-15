package com.cloudforge.controlplane.workload.controller;

import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;
import com.cloudforge.controlplane.workload.dto.WorkloadInventory;
import com.cloudforge.controlplane.workload.dto.WorkloadInventoryResponse;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReport;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReportResponse;
import com.cloudforge.controlplane.workload.service.WorkloadInventoryService;
import com.cloudforge.controlplane.workload.service.WorkloadStatusService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Receives workload status reports and inventories of Node
 * Agents.
 */
@RestController
@RequestMapping(
        value = "/api/v1/agents",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class WorkloadStatusController {

    private final WorkloadStatusService statusService;

    private final WorkloadInventoryService inventoryService;

    private final BearerCredentialExtractor credentialExtractor;

    public WorkloadStatusController(
            WorkloadStatusService statusService,
            WorkloadInventoryService inventoryService,
            BearerCredentialExtractor credentialExtractor
    ) {
        this.statusService = statusService;
        this.inventoryService = inventoryService;
        this.credentialExtractor = credentialExtractor;
    }

    @PostMapping(
            value = "/{nodeId}/workloads/status",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<WorkloadStatusReportResponse> report(
            @PathVariable("nodeId") UUID nodeId,
            @Valid @RequestBody WorkloadStatusReport report,
            HttpServletRequest servletRequest
    ) {
        String rawCredential =
                credentialExtractor.extract(servletRequest);

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(statusService.report(
                        nodeId,
                        rawCredential,
                        report
                ));
    }

    @PostMapping(
            value = "/{nodeId}/workloads/inventory",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<WorkloadInventoryResponse> inventory(
            @PathVariable("nodeId") UUID nodeId,
            @Valid @RequestBody WorkloadInventory inventory,
            HttpServletRequest servletRequest
    ) {
        String rawCredential =
                credentialExtractor.extract(servletRequest);

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(inventoryService.reconcile(
                        nodeId,
                        rawCredential,
                        inventory
                ));
    }
}
