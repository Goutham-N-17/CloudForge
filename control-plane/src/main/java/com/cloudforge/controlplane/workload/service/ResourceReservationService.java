package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.config.WorkloadProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.workload.domain.AvailableCapacity;
import com.cloudforge.controlplane.workload.domain.ReservationStatus;
import com.cloudforge.controlplane.workload.entity.ResourceReservation;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.repository.ResourceReservationRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Reserves and releases node resources.
 *
 * Every operation is part of a larger transaction that holds
 * the write lock of the node. The lock makes the sum of all
 * reservations stable until the new one is committed.
 */
@Service
public class ResourceReservationService {

    private final ResourceReservationRepository reservations;

    private final WorkloadProperties headroom;

    private final EntityManager entityManager;

    public ResourceReservationService(
            ResourceReservationRepository reservations,
            WorkloadProperties headroom,
            EntityManager entityManager
    ) {
        this.reservations = reservations;
        this.headroom = headroom;
        this.entityManager = entityManager;
    }

    /**
     * Reserves resources if the node still has enough.
     *
     * @param hostPort port to reserve, or null for none
     * @throws PlacementException if the request does not fit
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceReservation reserve(
            Node node,
            UUID workloadId,
            ResourceLimits limits,
            Integer hostPort,
            Instant now
    ) {
        requireLocked(node);

        AvailableCapacity available = AvailableCapacity.of(
                node,
                headroom,
                reservations.sumActiveByNodeId(node.getId())
        );

        if (!available.hasCpuFor(limits)) {
            throw new PlacementException(
                    PlacementException.Reason.INSUFFICIENT_CPU
            );
        }

        if (!available.hasMemoryFor(limits)) {
            throw new PlacementException(
                    PlacementException.Reason.INSUFFICIENT_MEMORY
            );
        }

        if (hostPort != null
                && reservations.existsByNodeIdAndHostPortAndStatus(
                        node.getId(),
                        hostPort,
                        ReservationStatus.ACTIVE
                )) {
            throw new PlacementException(
                    PlacementException.Reason.PORT_UNAVAILABLE
            );
        }

        ResourceReservation reservation = new ResourceReservation(
                workloadId,
                node.getId(),
                limits,
                hostPort,
                now
        );

        entityManager.persist(reservation);

        return reservation;
    }

    /**
     * Releases the active reservation of a workload.
     *
     * The caller must have confirmed that the container is not
     * running. An unknown state is not a reason to release.
     *
     * @return false if nothing was reserved
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean release(
            Node node,
            UUID workloadId,
            Instant now
    ) {
        requireLocked(node);

        return reservations
                .findByWorkloadIdAndStatus(
                        workloadId,
                        ReservationStatus.ACTIVE
                )
                .map(reservation -> reservation.release(now))
                .orElse(false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isReserved(UUID workloadId) {
        return reservations
                .findByWorkloadIdAndStatus(
                        workloadId,
                        ReservationStatus.ACTIVE
                )
                .isPresent();
    }

    private void requireLocked(Node node) {
        if (entityManager.getLockMode(node)
                != LockModeType.PESSIMISTIC_WRITE) {
            throw new IllegalStateException(
                    "The node must be locked before its"
                            + " reservations change"
            );
        }
    }
}
