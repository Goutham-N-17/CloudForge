package com.cloudforge.controlplane.workload.repository;

import com.cloudforge.controlplane.workload.entity.Workload;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkloadRepository
        extends JpaRepository<Workload, UUID> {

    Optional<Workload> findByDeployment_Id(UUID deploymentId);

    List<Workload> findAllByNodeIdOrderById(UUID nodeId);

    /**
     * Locks all workloads of a node in ID order. The node row
     * must be locked first.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT w
            FROM Workload w
            WHERE w.nodeId = :nodeId
            ORDER BY w.id
            """)
    List<Workload> findAllByNodeIdForUpdate(
            @Param("nodeId") UUID nodeId
    );

    /**
     * Locks a workload row. The node row must be locked first.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT w
            FROM Workload w
            WHERE w.id = :workloadId
            """)
    Optional<Workload> findByIdForUpdate(
            @Param("workloadId") UUID workloadId
    );

    /**
     * Returns the node without loading the workload, so that
     * the node can be locked first.
     */
    @Query("""
            SELECT w.nodeId
            FROM Workload w
            WHERE w.deployment.id = :deploymentId
            """)
    Optional<UUID> findNodeIdByDeploymentId(
            @Param("deploymentId") UUID deploymentId
    );

    /**
     * Locks a workload row. The node row must be locked first.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT w
            FROM Workload w
            WHERE w.deployment.id = :deploymentId
            """)
    Optional<Workload> findByDeploymentIdForUpdate(
            @Param("deploymentId") UUID deploymentId
    );
}
