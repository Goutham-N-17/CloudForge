package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.workload.dto.NodeSelection;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.exception.UnschedulableWorkloadException;
import com.cloudforge.controlplane.workload.service.NodeSelector;

import org.hibernate.exception.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Places, creates and changes deployments.
 */
@Service
public class DeploymentService {

    private static final Set<String> IDEMPOTENCY_CONSTRAINTS =
            Set.of(
                    "uq_deployments_idempotency_key",
                    "uq_commands_idempotency_key"
            );

    private final NodeSelector nodeSelector;

    private final DeploymentTransaction transaction;

    private final DeploymentOperationTransaction operations;

    public DeploymentService(
            NodeSelector nodeSelector,
            DeploymentTransaction transaction,
            DeploymentOperationTransaction operations
    ) {
        this.nodeSelector = nodeSelector;
        this.transaction = transaction;
        this.operations = operations;
    }

    /**
     * Creates a deployment on the best suitable node, or returns
     * the one that was already created for the same request.
     *
     * Each node is tried once in its own transaction, because
     * its capacity can change after the selection. Must not be
     * called inside a transaction.
     *
     * @throws UnschedulableWorkloadException if no node fits
     * @throws IdempotencyConflictException if the key was used
     *                                      for something else
     */
    @Transactional(propagation = Propagation.NEVER)
    public DeploymentResult deploy(DeploymentRequest request) {

        Optional<DeploymentResult> existing =
                transaction.findExisting(request);

        if (existing.isPresent()) {
            return existing.get();
        }

        NodeSelection selection = nodeSelector.select(
                request.limits(),
                request.port() == null
                        ? null
                        : request.port().hostPort()
        );

        Map<PlacementException.Reason, Long> rejections =
                new EnumMap<>(PlacementException.Reason.class);
        rejections.putAll(selection.rejections());

        for (UUID nodeId : selection.nodeIds()) {
            try {
                return transaction.deploy(nodeId, request);

            } catch (PlacementException rejection) {
                rejections.merge(
                        rejection.getReason(),
                        1L,
                        Long::sum
                );

            } catch (DataIntegrityViolationException violation) {
                throw translate(violation);
            }
        }

        // An equal request may have created the deployment after the
        // first lookup and taken the capacity or the port it needs.
        return transaction.findExisting(request).orElseThrow(
                () -> new UnschedulableWorkloadException(rejections)
        );
    }

    /** See {@link DeploymentOperationTransaction#stop}. */
    @Transactional(propagation = Propagation.NEVER)
    public void stop(UUID deploymentId, UUID idempotencyKey) {
        try {
            operations.stop(deploymentId, idempotencyKey);
        } catch (DataIntegrityViolationException violation) {
            throw translate(violation);
        }
    }

    /** See {@link DeploymentOperationTransaction#restart}. */
    @Transactional(propagation = Propagation.NEVER)
    public void restart(UUID deploymentId, UUID idempotencyKey) {
        try {
            operations.restart(deploymentId, idempotencyKey);
        } catch (DataIntegrityViolationException violation) {
            throw translate(violation);
        }
    }

    /**
     * Equal requests wait for the same lock, so a key that is
     * already stored belongs to a different request.
     */
    private static RuntimeException translate(
            DataIntegrityViolationException violation
    ) {
        boolean keyUsed = violation.getCause()
                instanceof ConstraintViolationException cause
                && cause.getConstraintName() != null
                && IDEMPOTENCY_CONSTRAINTS.contains(
                        cause.getConstraintName()
                );

        return keyUsed
                ? new IdempotencyConflictException()
                : violation;
    }
}
