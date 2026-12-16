package com.cloudforge.controlplane.gateway.repository;

import com.cloudforge.controlplane.gateway.dto.GatewayBackendRow;
import com.cloudforge.controlplane.workload.entity.Workload;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

public interface GatewayRouteRepository
        extends Repository<Workload, UUID> {

    /**
     * Workloads that should run, were last observed running and
     * are placed on a READY node, with a published host port.
     * Reads without locks.
     */
    @Query("""
            SELECT new com.cloudforge.controlplane.gateway.dto.GatewayBackendRow(
                p.name, a.name, d.id, r.hostPort, d.createdAt
            )
            FROM Workload w
            JOIN w.deployment d
            JOIN d.release r
            JOIN r.application a
            JOIN a.project p,
            Node n
            WHERE n.id = w.nodeId
              AND n.status = com.cloudforge.common.enums.NodeStatus.READY
              AND w.desiredState
                  = com.cloudforge.controlplane.workload.domain.DesiredWorkloadState.RUNNING
              AND w.observedState = com.cloudforge.common.enums.WorkloadState.RUNNING
              AND r.hostPort IS NOT NULL
            ORDER BY p.name, a.name, d.createdAt, d.id
            """)
    List<GatewayBackendRow> findRoutableBackends();
}
