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
 * Places and creates deployments.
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

    public DeploymentService(
            NodeSelector nodeSelector,
            DeploymentTransaction transaction
    ) {
        this.nodeSelector = nodeSelector;
        this.transaction = transaction;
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

                // Equal requests wait for the application lock,
                // so the key belongs to a different request.
                if (isIdempotencyViolation(violation)) {
                    throw new IdempotencyConflictException();
                }
                throw violation;
            }
        }

        throw new UnschedulableWorkloadException(rejections);
    }

    private static boolean isIdempotencyViolation(
            DataIntegrityViolationException violation
    ) {
        return violation.getCause()
                instanceof ConstraintViolationException cause
                && cause.getConstraintName() != null
                && IDEMPOTENCY_CONSTRAINTS.contains(
                        cause.getConstraintName()
                );
    }
}
