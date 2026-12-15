package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.config.WorkloadProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;
import com.cloudforge.controlplane.workload.domain.AvailableCapacity;
import com.cloudforge.controlplane.workload.dto.NodeReservedCapacity;
import com.cloudforge.controlplane.workload.dto.NodeSelection;
import com.cloudforge.controlplane.workload.dto.ReservedCapacity;
import com.cloudforge.controlplane.workload.exception.PlacementException.Reason;
import com.cloudforge.controlplane.workload.repository.ResourceReservationRepository;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orders the nodes that can run a workload.
 *
 * Reads without locks, so the result is only a proposal. The
 * deployment transaction checks the chosen node again.
 */
@Component
public class NodeSelector {

    private static final ReservedCapacity NOTHING_RESERVED =
            new ReservedCapacity(0, 0);

    private static final Comparator<Candidate> BEST_FIRST =
            Comparator.comparingDouble(Candidate::freeShare)
                    .reversed()
                    .thenComparing(Candidate::nodeId);

    private final NodeRepository nodes;

    private final ResourceReservationRepository reservations;

    private final NodeHealthPolicy healthPolicy;

    private final WorkloadProperties headroom;

    private final Clock clock;

    public NodeSelector(
            NodeRepository nodes,
            ResourceReservationRepository reservations,
            NodeHealthPolicy healthPolicy,
            WorkloadProperties headroom,
            Clock clock
    ) {
        this.nodes = nodes;
        this.reservations = reservations;
        this.healthPolicy = healthPolicy;
        this.headroom = headroom;
        this.clock = clock;
    }

    /**
     * @param hostPort port the workload publishes, or null
     */
    @Transactional(readOnly = true)
    public NodeSelection select(
            ResourceLimits limits,
            Integer hostPort
    ) {
        List<Node> ready = nodes
                .findAllByStatusAndReconciliationRequiredFalse(
                        NodeStatus.READY
                );

        // Read after the nodes, because a heartbeat must not be
        // newer than the time it is compared with.
        Instant now = clock.instant();

        Map<UUID, ReservedCapacity> reserved = reservations
                .sumActiveByNode()
                .stream()
                .collect(Collectors.toMap(
                        NodeReservedCapacity::nodeId,
                        NodeReservedCapacity::capacity
                ));

        Set<UUID> portUsers = hostPort == null
                ? Set.of()
                : reservations.findNodeIdsByActiveHostPort(hostPort);

        Map<Reason, Long> rejections = new EnumMap<>(Reason.class);
        List<Candidate> candidates = new ArrayList<>();

        long otherNodes = nodes.count() - ready.size();

        if (otherNodes > 0) {
            rejections.put(Reason.NODE_NOT_ELIGIBLE, otherNodes);
        }

        for (Node node : ready) {

            AvailableCapacity available = AvailableCapacity.of(
                    node,
                    headroom,
                    reserved.getOrDefault(
                            node.getId(),
                            NOTHING_RESERVED
                    )
            );

            Reason rejection = rejection(
                    healthPolicy.isSchedulingEligible(node, now),
                    available,
                    limits,
                    portUsers.contains(node.getId())
            );

            if (rejection != null) {
                rejections.merge(rejection, 1L, Long::sum);
                continue;
            }

            AvailableCapacity total = AvailableCapacity.of(
                    node,
                    headroom,
                    NOTHING_RESERVED
            );

            candidates.add(new Candidate(
                    node.getId(),
                    available.freeShareAfter(limits, total)
            ));
        }

        return new NodeSelection(
                candidates.stream()
                        .sorted(BEST_FIRST)
                        .map(Candidate::nodeId)
                        .toList(),
                rejections
        );
    }

    private static Reason rejection(
            boolean eligible,
            AvailableCapacity available,
            ResourceLimits limits,
            boolean portUsed
    ) {
        if (!eligible) {
            return Reason.NODE_NOT_ELIGIBLE;
        }
        if (!available.hasCpuFor(limits)) {
            return Reason.INSUFFICIENT_CPU;
        }
        if (!available.hasMemoryFor(limits)) {
            return Reason.INSUFFICIENT_MEMORY;
        }
        return portUsed ? Reason.PORT_UNAVAILABLE : null;
    }

    private record Candidate(UUID nodeId, double freeShare) {
    }
}
