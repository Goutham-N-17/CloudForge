package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseCreateRequest;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabasePageResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResult;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Managed databases of one project.
 *
 * ProjectAccessConfiguration requires the operator token or a
 * token of the project in the path. A request is accepted when it
 * is stored. The database is created later.
 */
@RestController
@RequestMapping(
        value = "/api/v1/projects/{project}/databases",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class ManagedDatabaseController {

    private final ManagedDatabaseService databases;

    public ManagedDatabaseController(
            ManagedDatabaseService databases
    ) {
        this.databases = databases;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ManagedDatabaseResponse> request(
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @PathVariable("project") String project,
            @RequestBody ManagedDatabaseCreateRequest request
    ) {
        ManagedDatabaseResult result = databases.request(
                request.toRequest(idempotencyKey, project)
        );

        return respond(
                result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK,
                result.database()
        );
    }

    @GetMapping
    public ResponseEntity<ManagedDatabasePageResponse> list(
            @PathVariable("project") String project,
            @RequestParam(name = "after", required = false) UUID after,
            @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        return respond(
                HttpStatus.OK,
                databases.list(project, after, limit)
        );
    }

    @GetMapping("/{databaseId}")
    public ResponseEntity<ManagedDatabaseResponse> get(
            @PathVariable("project") String project,
            @PathVariable("databaseId") UUID databaseId
    ) {
        return respond(
                HttpStatus.OK,
                databases.get(project, databaseId)
        );
    }

    private static <T> ResponseEntity<T> respond(
            HttpStatus status,
            T body
    ) {
        return ResponseEntity
                .status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
