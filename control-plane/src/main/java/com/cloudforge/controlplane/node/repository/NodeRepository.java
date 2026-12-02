package com.cloudforge.controlplane.node.repository;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NodeRepository extends JpaRepository<Node, UUID> {

        // ========================================================
        // A. Node identity and registration
        // ========================================================

        Optional<Node> findByNodeName(String nodeName);

        boolean existsByNodeName(String nodeName);

        // ========================================================
        // B. Node lifecycle queries
        // ========================================================

        Page<Node> findByStatus(
                        NodeStatus status,
                        Pageable pageable);

        Page<Node> findByStatusNot(
                        NodeStatus status,
                        Pageable pageable);

        List<Node> findAllByStatus(NodeStatus status);

        long countByStatus(NodeStatus status);

        // ========================================================
        // C. Scheduler eligibility
        // ========================================================

        List<Node> findAllByStatusAndReconciliationRequiredFalse(
                        NodeStatus status);

        // ========================================================
        // D. Node health monitoring
        // ========================================================

        @Query("""
                        SELECT n
                        FROM Node n
                        WHERE n.status IN :statuses
                          AND (
                              n.lastHeartbeatAt < :cutoff
                              OR (
                                  n.lastHeartbeatAt IS NULL
                                  AND n.createdAt < :cutoff
                              )
                          )
                        ORDER BY n.id ASC
                        """)
        List<Node> findHeartbeatOverdueNodes(
                        @Param("statuses") Collection<NodeStatus> statuses,
                        @Param("cutoff") Instant cutoff,
                        Pageable pageable);

        // ========================================================
        // E. Concurrency control
        // ========================================================

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT n
                        FROM Node n
                        WHERE n.id = :nodeId
                        """)
        Optional<Node> findByIdForUpdate(
                        @Param("nodeId") UUID nodeId);

        @Query(value = """
                        SELECT n.id
                        FROM nodes n
                        WHERE
                            (
                                (
                                    n.status IN ('REGISTERING', 'READY')
                                    AND COALESCE(
                                        n.last_heartbeat_at,
                                        n.created_at
                                    ) <= :suspectCutoff
                                )
                                OR
                                (
                                    n.status = 'SUSPECT'
                                    AND COALESCE(
                                        n.last_heartbeat_at,
                                        n.created_at
                                    ) <= :unreachableCutoff
                                )
                            )
                            AND (
                                CAST(:afterId AS uuid) IS NULL
                                OR n.id > CAST(:afterId AS uuid)
                            )
                        ORDER BY n.id ASC
                        """, nativeQuery = true)
        List<UUID> findHealthCheckCandidateIds(

                        @Param("suspectCutoff") Instant suspectCutoff,

                        @Param("unreachableCutoff") Instant unreachableCutoff,

                        @Param("afterId") UUID afterId,

                        Pageable pageable);

}