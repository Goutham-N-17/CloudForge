package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.dto.ProjectStorageResponse;
import com.cloudforge.controlplane.provisioning.dto.StoragePoolResponse;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseService;
import com.cloudforge.controlplane.provisioning.service.StorageAccounting;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reserved and measured storage of managed databases. The pool is
 * for the operator only (OperatorAccessConfiguration); a project
 * sees its own storage (ProjectAccessConfiguration).
 */
@RestController
public class ManagedStorageController {

    private final ManagedDatabaseService databases;

    private final StorageAccounting storage;

    public ManagedStorageController(
            ManagedDatabaseService databases,
            StorageAccounting storage
    ) {
        this.databases = databases;
        this.storage = storage;
    }

    @GetMapping(
            value = "/api/v1/provisioning/storage",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<StoragePoolResponse> pool() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(storage.pool());
    }

    @GetMapping(
            value = "/api/v1/projects/{project}/storage",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ProjectStorageResponse> project(
            @PathVariable("project") String project
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(databases.storage(project));
    }
}
