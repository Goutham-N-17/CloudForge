package com.cloudforge.controlplane.workload.repository;

import com.cloudforge.controlplane.workload.domain.ReservationStatus;
import com.cloudforge.controlplane.workload.entity.ResourceReservation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ResourceReservationRepository
        extends JpaRepository<ResourceReservation, UUID> {

    Optional<ResourceReservation> findByWorkloadIdAndStatus(
            UUID workloadId,
            ReservationStatus status
    );

    List<ResourceReservation> findAllByNodeIdAndStatus(
            UUID nodeId,
            ReservationStatus status
    );
}
