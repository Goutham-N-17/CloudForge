package com.cloudforge.controlplane.auth.controller;

import com.cloudforge.controlplane.audit.domain.AuditAction;
import com.cloudforge.controlplane.audit.web.AuditContext;
import com.cloudforge.controlplane.audit.web.Audited;
import com.cloudforge.controlplane.auth.dto.IssuedProjectToken;
import com.cloudforge.controlplane.auth.dto.ProjectTokenCreateRequest;
import com.cloudforge.controlplane.auth.dto.ProjectTokenListResponse;
import com.cloudforge.controlplane.auth.service.ProjectAccessTokenService;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Tokens of a project, managed by the operator.
 *
 * OperatorAccessConfiguration requires the operator token for
 * every path of this controller. A project token cannot issue or
 * revoke tokens.
 */
@RestController
@RequestMapping(
        value = "/api/v1/projects/{project}/tokens",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class ProjectTokenController {

    private final ProjectAccessTokenService tokens;

    public ProjectTokenController(ProjectAccessTokenService tokens) {
        this.tokens = tokens;
    }

    @Audited(AuditAction.PROJECT_TOKEN_ISSUE)
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<IssuedProjectToken> issue(
            @PathVariable("project") String project,
            @RequestBody ProjectTokenCreateRequest request,
            HttpServletRequest httpRequest
    ) {
        IssuedProjectToken issued = tokens.issue(
                project,
                request.lifetimeDays()
        );
        AuditContext.resource(httpRequest, issued.tokenId());

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(issued);
    }

    @GetMapping
    public ResponseEntity<ProjectTokenListResponse> list(
            @PathVariable("project") String project
    ) {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(tokens.list(project));
    }

    @Audited(AuditAction.PROJECT_TOKEN_REVOKE)
    @DeleteMapping("/{tokenId}")
    public ResponseEntity<Void> revoke(
            @PathVariable("project") String project,
            @PathVariable("tokenId") UUID tokenId
    ) {
        tokens.revoke(project, tokenId);

        return ResponseEntity
                .noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
