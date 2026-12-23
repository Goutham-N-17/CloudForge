package com.cloudforge.controlplane.provisioning.controller;

import com.cloudforge.controlplane.audit.domain.AuditAction;
import com.cloudforge.controlplane.audit.web.AuditContext;
import com.cloudforge.controlplane.audit.web.Audited;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseCreateRequest;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseCredentialsResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseDeleteRequest;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabasePageResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResult;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseCredentialService;
import com.cloudforge.controlplane.provisioning.service.ManagedDatabaseService;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 *
 * Every answer is marked no-store. Only the answer of the
 * credentials contains a password, and only in its body.
 */
@RestController
@RequestMapping(
        value = "/api/v1/projects/{project}/databases",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class ManagedDatabaseController {

    private final ManagedDatabaseService databases;

    private final ManagedDatabaseCredentialService credentials;

    public ManagedDatabaseController(
            ManagedDatabaseService databases,
            ManagedDatabaseCredentialService credentials
    ) {
        this.databases = databases;
        this.credentials = credentials;
    }

    @Audited(AuditAction.DATABASE_CREATE)
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ManagedDatabaseResponse> request(
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @PathVariable("project") String project,
            @RequestBody ManagedDatabaseCreateRequest request,
            HttpServletRequest httpRequest
    ) {
        ManagedDatabaseResult result = databases.request(
                request.toRequest(idempotencyKey, project)
        );
        AuditContext.resource(httpRequest, result.database().databaseId());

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

    /**
     * Confirms the deletion of a database, whose name the body
     * repeats. The worker removes the objects later.
     */
    @Audited(AuditAction.DATABASE_DELETE)
    @DeleteMapping(
            value = "/{databaseId}",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ManagedDatabaseResponse> delete(
            @PathVariable("project") String project,
            @PathVariable("databaseId") UUID databaseId,
            @RequestBody ManagedDatabaseDeleteRequest request
    ) {
        ManagedDatabaseResult result = databases.delete(
                project,
                databaseId,
                request.confirmName()
        );

        return respond(
                result.created() ? HttpStatus.ACCEPTED : HttpStatus.OK,
                result.database()
        );
    }

    /**
     * Sets a new password of a ready database and returns it once.
     * Asking again replaces it.
     */
    @Audited(AuditAction.DATABASE_CREDENTIALS_ISSUE)
    @PostMapping("/{databaseId}/credentials")
    public ResponseEntity<ManagedDatabaseCredentialsResponse> issueCredentials(
            @PathVariable("project") String project,
            @PathVariable("databaseId") UUID databaseId
    ) {
        return respond(
                HttpStatus.OK,
                credentials.issue(project, databaseId)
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
