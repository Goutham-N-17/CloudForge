package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.deployment.exception.DeploymentOperationException;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.repository.WorkloadRepository;
import com.cloudforge.controlplane.workload.service.ResourceReservationService;
import com.cloudforge.controlplane.workload.service.WorkloadCommandFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Requests a new state for an existing deployment.
 *
 * Every transaction locks the node first. Claims, results and
 * lease recovery lock it too, so the latest command cannot
 * change while a new one is added.
 */
@Service
public class DeploymentOperationTransaction {

    private static final Set<CommandType> STOP_TYPES =
            EnumSet.of(CommandType.WORKLOAD_STOP);

    private static final Set<CommandType> RESTART_TYPES =
            EnumSet.of(
                    CommandType.WORKLOAD_START,
                    CommandType.WORKLOAD_RESTART
            );

    private final NodeRepository nodes;

    private final WorkloadRepository workloads;

    private final CommandRepository commands;

    private final ResourceReservationService reservations;

    private final WorkloadCommandFactory commandFactory;

    private final NodeHealthPolicy healthPolicy;

    private final Clock clock;

    public DeploymentOperationTransaction(
            NodeRepository nodes,
            WorkloadRepository workloads,
            CommandRepository commands,
            ResourceReservationService reservations,
            WorkloadCommandFactory commandFactory,
            NodeHealthPolicy healthPolicy,
            Clock clock
    ) {
        this.nodes = nodes;
        this.workloads = workloads;
        this.commands = commands;
        this.reservations = reservations;
        this.commandFactory = commandFactory;
        this.healthPolicy = healthPolicy;
        this.clock = clock;
    }

    /**
     * Requests that the workload stops.
     *
     * Its resources stay reserved until the Agent confirms that
     * the container is not running. Nothing happens if they were
     * already released.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void stop(UUID deploymentId, UUID idempotencyKey) {

        Node node = lockNode(deploymentId);
        Workload workload = lockWorkload(deploymentId);

        if (isRepeated(workload, idempotencyKey, STOP_TYPES)) {
            return;
        }

        requireFinishedOperation(workload);

        if (!reservations.isReserved(workload.getId())) {
            return;
        }

        // Commands of a disabled node are never claimed.
        if (node.getStatus() == NodeStatus.DISABLED) {
            throw notEligible();
        }

        Instant now = currentTime();

        workload.requestState(DesiredWorkloadState.STOPPED, now);
        commands.saveAndFlush(
                commandFactory.stop(workload, idempotencyKey, now)
        );
    }

    /**
     * Requests a fresh start of the workload on its node.
     *
     * A stopped workload must reserve its resources again. Only
     * a workload whose latest command succeeded is restarted. In
     * every other case the container may be missing, and the
     * start command can create it.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void restart(UUID deploymentId, UUID idempotencyKey) {

        Node node = lockNode(deploymentId);
        Workload workload = lockWorkload(deploymentId);

        if (isRepeated(workload, idempotencyKey, RESTART_TYPES)) {
            return;
        }

        Optional<Command> latest = requireFinishedOperation(workload);
        Instant now = currentTime();

        if (!healthPolicy.isSchedulingEligible(node, now)) {
            throw notEligible();
        }

        Release release = workload.getDeployment().getRelease();
        boolean reserved = reservations.isReserved(workload.getId());

        if (!reserved) {
            reservations.reserve(
                    node,
                    workload.getId(),
                    release.getLimits(),
                    release.getHostPort(),
                    now
            );
        }

        boolean started = reserved
                && latest.isPresent()
                && latest.get().getStatus()
                        == CommandStatus.SUCCEEDED;

        workload.requestState(DesiredWorkloadState.RUNNING, now);
        commands.saveAndFlush(started
                ? commandFactory.restart(
                        workload,
                        idempotencyKey,
                        now
                )
                : commandFactory.start(
                        workload,
                        release,
                        idempotencyKey,
                        now
                ));
    }

    // ========================================================
    // Locks and preconditions
    // ========================================================

    private Node lockNode(UUID deploymentId) {
        return workloads.findNodeIdByDeploymentId(deploymentId)
                .flatMap(nodes::findByIdForUpdate)
                .orElseThrow(() -> new DeploymentOperationException(
                        DeploymentOperationException.Reason
                                .DEPLOYMENT_NOT_FOUND
                ));
    }

    private Workload lockWorkload(UUID deploymentId) {
        return workloads
                .findByDeploymentIdForUpdate(deploymentId)
                .orElseThrow();
    }

    /**
     * Returns whether the key already created this operation.
     *
     * The start command of the deploy request used the key of
     * the deployment, which is not valid for later operations.
     */
    private boolean isRepeated(
            Workload workload,
            UUID idempotencyKey,
            Set<CommandType> types
    ) {
        Optional<Command> existing =
                commands.findByIdempotencyKey(idempotencyKey);

        if (existing.isEmpty()) {
            return false;
        }

        Command command = existing.get();

        if (!workload.getId().equals(command.getWorkloadId())
                || !types.contains(command.getCommandType())
                || idempotencyKey.equals(workload.getDeployment()
                        .getIdempotencyKey())) {
            throw new IdempotencyConflictException();
        }

        return true;
    }

    private Optional<Command> requireFinishedOperation(
            Workload workload
    ) {
        Optional<Command> latest = commands
                .findFirstByWorkloadIdOrderByCreatedAtDescIdDesc(
                        workload.getId()
                );

        if (latest.isPresent()
                && latest.get().getStatus().isActive()) {
            throw new DeploymentOperationException(
                    DeploymentOperationException.Reason
                            .OPERATION_IN_PROGRESS
            );
        }

        return latest;
    }

    private Instant currentTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static PlacementException notEligible() {
        return new PlacementException(
                PlacementException.Reason.NODE_NOT_ELIGIBLE
        );
    }
}
