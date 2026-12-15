package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;
import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;
import com.cloudforge.controlplane.workload.dto.WorkloadInventory;
import com.cloudforge.controlplane.workload.dto.WorkloadInventoryResponse;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReport;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.entity.WorkloadEvent;
import com.cloudforge.controlplane.workload.exception.WorkloadReportException;
import com.cloudforge.controlplane.workload.repository.ResourceReservationRepository;
import com.cloudforge.controlplane.workload.repository.WorkloadEventRepository;
import com.cloudforge.controlplane.workload.repository.WorkloadRepository;

import jakarta.validation.Validator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Compares the complete container inventory of a node with the
 * desired state of its workloads.
 *
 * The comparison records observations only. It never creates,
 * stops or deletes a container and never releases a
 * reservation.
 */
@Service
public class WorkloadInventoryService {

    private final ReportingNodeGuard guard;

    private final NodeRepository nodes;

    private final CommandRepository commands;

    private final WorkloadRepository workloads;

    private final ResourceReservationRepository reservations;

    private final WorkloadEventRepository events;

    private final Validator validator;

    private final Clock clock;

    public WorkloadInventoryService(
            ReportingNodeGuard guard,
            NodeRepository nodes,
            CommandRepository commands,
            WorkloadRepository workloads,
            ResourceReservationRepository reservations,
            WorkloadEventRepository events,
            Validator validator,
            Clock clock
    ) {
        this.guard = guard;
        this.nodes = nodes;
        this.commands = commands;
        this.workloads = workloads;
        this.reservations = reservations;
        this.events = events;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public WorkloadInventoryResponse reconcile(
            UUID nodeId,
            String rawCredential,
            WorkloadInventory inventory
    ) {
        if (nodeId == null
                || inventory == null
                || !validator.validate(inventory).isEmpty()) {
            throw new WorkloadReportException(
                    WorkloadReportException.Reason.INVALID_REQUEST
            );
        }

        Node node = guard.lock(
                nodeId,
                rawCredential,
                inventory.registrationEpoch(),
                inventory.sequence()
        );

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        // Lock order: node, commands, workloads.
        List<Command> unresolved =
                commands.findAllByNodeTypeAndStatusForUpdate(
                        nodeId,
                        CommandType.WORKLOAD_RESTART,
                        CommandStatus.RECONCILING
                );

        List<Workload> owned = workloads.findAllByNodeIdForUpdate(nodeId);

        // Reservations of the node change only under its lock.
        Set<UUID> reserved =
                reservations.findActiveWorkloadIdsByNodeId(nodeId);

        Map<UUID, WorkloadStatusReport.Observation> containers =
                new HashMap<>();
        inventory.containers().forEach(container ->
                containers.put(container.workloadId(), container));

        Map<UUID, WorkloadInventory.Undetermined> undetermined =
                new HashMap<>();
        inventory.undetermined().forEach(entry ->
                undetermined.put(entry.workloadId(), entry));

        Comparison comparison = new Comparison();
        Set<UUID> ownedIds = new HashSet<>();

        for (Workload workload : owned) {

            ownedIds.add(workload.getId());

            compare(
                    workload,
                    containers.get(workload.getId()),
                    undetermined.containsKey(workload.getId()),
                    reserved.contains(workload.getId()),
                    inventory,
                    now,
                    comparison
            );
        }

        // Containers of no workload of this node are never touched.
        containers.values()
                .stream()
                .filter(container ->
                        !ownedIds.contains(container.workloadId()))
                .forEach(container -> {
                    comparison.unexpected++;
                    if (container.state() == WorkloadState.RUNNING) {
                        comparison.untracked++;
                    }
                });

        undetermined.keySet()
                .stream()
                .filter(workloadId -> !ownedIds.contains(workloadId))
                .forEach(workloadId -> {
                    comparison.unexpected++;
                    comparison.untracked++;
                });

        comparison.untracked += inventory.unidentifiedContainers();

        // The inventory shows the state that an unanswered
        // restart left behind, so it no longer blocks.
        for (Command command : unresolved) {
            command.markFailed(now);
        }

        // Never cleared otherwise. A later inventory with
        // untracked containers does not set it again.
        if (comparison.untracked == 0) {
            node.completeReconciliation(now);
        }

        node.acceptWorkloadReport(inventory.sequence(), now);
        nodes.flush();

        return new WorkloadInventoryResponse(
                node.getId(),
                node.getRegistrationEpoch(),
                inventory.sequence(),
                node.isReconciliationRequired(),
                comparison.matching,
                comparison.missing,
                comparison.mismatched,
                comparison.uncertain,
                comparison.unexpected,
                comparison.untracked,
                unresolved.size()
        );
    }

    private void compare(
            Workload workload,
            WorkloadStatusReport.Observation container,
            boolean isUndetermined,
            boolean isReserved,
            WorkloadInventory inventory,
            Instant now,
            Comparison comparison
    ) {
        if (isUndetermined) {

            // It may run, which only a reservation accounts for.
            comparison.uncertain++;
            if (!isReserved) {
                comparison.untracked++;
            }
            return;
        }

        if (container == null) {

            record(workload, WorkloadState.ABSENT, null, null,
                    inventory, now);

            if (workload.getDesiredState()
                    == DesiredWorkloadState.RUNNING) {
                comparison.missing++;
            } else {
                comparison.matching++;
            }
            return;
        }

        boolean running = container.state() == WorkloadState.RUNNING;

        if (running && !isReserved) {
            comparison.untracked++;
        }

        // A container of another generation is not an
        // observation of this workload.
        if (container.generation() != workload.getGeneration()) {
            comparison.mismatched++;
            return;
        }

        record(
                workload,
                container.state(),
                container.runtimeId(),
                container.exitCode(),
                inventory,
                now
        );

        boolean shouldRun = workload.getDesiredState()
                == DesiredWorkloadState.RUNNING;

        if (shouldRun == running) {
            comparison.matching++;
        } else {
            comparison.mismatched++;
        }
    }

    private void record(
            Workload workload,
            WorkloadState state,
            String runtimeId,
            Integer exitCode,
            WorkloadInventory inventory,
            Instant now
    ) {
        boolean changed = workload.observe(
                state,
                runtimeId,
                exitCode,
                inventory.registrationEpoch(),
                inventory.sequence(),
                now
        );

        if (changed) {
            events.save(new WorkloadEvent(
                    workload,
                    WorkloadEventSource.INVENTORY
            ));
        }
    }

    private static final class Comparison {

        private int matching;

        private int missing;

        private int mismatched;

        private int uncertain;

        private int unexpected;

        private int untracked;
    }
}
