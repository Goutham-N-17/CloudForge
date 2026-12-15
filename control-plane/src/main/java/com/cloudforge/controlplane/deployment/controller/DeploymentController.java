package com.cloudforge.controlplane.deployment.controller;

import com.cloudforge.controlplane.deployment.dto.DeploymentCreateRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResponse;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.service.DeploymentQueryService;
import com.cloudforge.controlplane.deployment.service.DeploymentService;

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
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Deployment API for operators.
 *
 * OperatorAccessConfiguration requires the operator token for
 * every path of this controller. Changing requests are accepted
 * when their command is stored. The Agent executes it later.
 */
@RestController
@RequestMapping(
        value = "/api/v1/deployments",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class DeploymentController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final DeploymentService deployments;

    private final DeploymentQueryService queries;

    public DeploymentController(
            DeploymentService deployments,
            DeploymentQueryService queries
    ) {
        this.deployments = deployments;
        this.queries = queries;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DeploymentResponse> deploy(
            @RequestHeader(IDEMPOTENCY_KEY) UUID idempotencyKey,
            @RequestBody DeploymentCreateRequest request
    ) {
        DeploymentResult result = deployments.deploy(
                request.toRequest(idempotencyKey)
        );

        return respond(
                result.created() ? HttpStatus.CREATED : HttpStatus.OK,
                result.deploymentId()
        );
    }

    @GetMapping("/{deploymentId}")
    public ResponseEntity<DeploymentResponse> get(
            @PathVariable("deploymentId") UUID deploymentId
    ) {
        return respond(HttpStatus.OK, deploymentId);
    }

    @PostMapping("/{deploymentId}/stop")
    public ResponseEntity<DeploymentResponse> stop(
            @RequestHeader(IDEMPOTENCY_KEY) UUID idempotencyKey,
            @PathVariable("deploymentId") UUID deploymentId
    ) {
        deployments.stop(deploymentId, idempotencyKey);

        return respond(HttpStatus.ACCEPTED, deploymentId);
    }

    @PostMapping("/{deploymentId}/restart")
    public ResponseEntity<DeploymentResponse> restart(
            @RequestHeader(IDEMPOTENCY_KEY) UUID idempotencyKey,
            @PathVariable("deploymentId") UUID deploymentId
    ) {
        deployments.restart(deploymentId, idempotencyKey);

        return respond(HttpStatus.ACCEPTED, deploymentId);
    }

    private ResponseEntity<DeploymentResponse> respond(
            HttpStatus status,
            UUID deploymentId
    ) {
        return ResponseEntity
                .status(status)
                .cacheControl(CacheControl.noStore())
                .body(queries.get(deploymentId));
    }
}
