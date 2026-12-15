package com.cloudforge.controlplane.workload.repository;

import com.cloudforge.controlplane.workload.domain.ReservationStatus;
import com.cloudforge.controlplane.workload.dto.NodeReservedCapacity;
import com.cloudforge.controlplane.workload.dto.ReservedCapacity;
import com.cloudforge.controlplane.workload.entity.ResourceReservation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    boolean existsByNodeIdAndHostPortAndStatus(
            UUID nodeId,
            Integer hostPort,
            ReservationStatus status
    );

    @Query("""
            SELECT new com.cloudforge.controlplane.workload.dto
                    .ReservedCapacity(
                COALESCE(SUM(r.cpuMillicores), 0L),
                COALESCE(SUM(r.memoryMib), 0L)
            )
            FROM ResourceReservation r
            WHERE r.nodeId = :nodeId
              AND r.status = com.cloudforge.controlplane.workload
                    .domain.ReservationStatus.ACTIVE
            """)
    ReservedCapacity sumActiveByNodeId(
            @Param("nodeId") UUID nodeId
    );

    @Query("""
            SELECT new com.cloudforge.controlplane.workload.dto
                    .NodeReservedCapacity(
                r.nodeId,
                SUM(r.cpuMillicores),
                SUM(r.memoryMib)
            )
            FROM ResourceReservation r
            WHERE r.status = com.cloudforge.controlplane.workload
                    .domain.ReservationStatus.ACTIVE
            GROUP BY r.nodeId
            """)
    List<NodeReservedCapacity> sumActiveByNode();

    @Query("""
            SELECT r.nodeId
            FROM ResourceReservation r
            WHERE r.hostPort = :hostPort
              AND r.status = com.cloudforge.controlplane.workload
                    .domain.ReservationStatus.ACTIVE
            """)
    Set<UUID> findNodeIdsByActiveHostPort(
            @Param("hostPort") Integer hostPort
    );

    @Query("""
            SELECT r.workloadId
            FROM ResourceReservation r
            WHERE r.nodeId = :nodeId
              AND r.status = com.cloudforge.controlplane.workload
                    .domain.ReservationStatus.ACTIVE
            """)
    Set<UUID> findActiveWorkloadIdsByNodeId(
            @Param("nodeId") UUID nodeId
    );
}
