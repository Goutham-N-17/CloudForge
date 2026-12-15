package com.cloudforge.controlplane.command.repository;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.controlplane.command.entity.Command;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommandRepository
                extends JpaRepository<Command, UUID> {

        // ========================================================
        // A. Idempotency queries
        // ========================================================

        Optional<Command> findByIdempotencyKey(
                        UUID idempotencyKey);

        boolean existsByIdempotencyKey(
                        UUID idempotencyKey);

        // ========================================================
        // B. Node command history
        // ========================================================

        Page<Command> findAllByNodeId(
                        UUID nodeId,
                        Pageable pageable);

        Page<Command> findAllByNodeIdAndStatus(
                        UUID nodeId,
                        CommandStatus status,
                        Pageable pageable);

        long countByNodeIdAndStatus(
                        UUID nodeId,
                        CommandStatus status);

        // ========================================================
        // C. Transactional command locking
        // ========================================================

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT c
                        FROM Command c
                        WHERE c.id = :commandId
                        """)
        Optional<Command> findByIdForUpdate(
                        @Param("commandId") UUID commandId);

        // ========================================================
        // D. Pending command candidate selection
        // ========================================================

        /**
         * Commands that start a container are skipped while the
         * node still has to reconcile its workloads, so they do
         * not block other commands.
         */
        @Query(value = """
                        SELECT id
                        FROM commands
                        WHERE node_id = :nodeId
                          AND status = 'PENDING'
                          AND available_at <= :now
                          AND expires_at > :now
                          AND attempt_count < max_attempts
                          AND (
                              :reconciled
                              OR command_type NOT IN (
                                  'WORKLOAD_START',
                                  'WORKLOAD_RESTART'
                              )
                          )
                        ORDER BY
                            priority DESC,
                            created_at ASC,
                            id ASC
                        LIMIT 1
                        FOR UPDATE SKIP LOCKED
                        """, nativeQuery = true)
        Optional<UUID> findNextClaimableCommandIdForUpdate(
                        @Param("nodeId") UUID nodeId,
                        @Param("now") Instant now,
                        @Param("reconciled") boolean reconciled);

        // ========================================================
        // Workload commands
        // ========================================================

        Optional<Command> findFirstByWorkloadIdOrderByCreatedAtDescIdDesc(
                        UUID workloadId);

        /**
         * Locks the commands of one type and status of a node
         * in ID order. The node row must be locked first.
         */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("""
                        SELECT c
                        FROM Command c
                        WHERE c.nodeId = :nodeId
                          AND c.commandType = :commandType
                          AND c.status = :status
                        ORDER BY c.id
                        """)
        List<Command> findAllByNodeTypeAndStatusForUpdate(
                        @Param("nodeId") UUID nodeId,
                        @Param("commandType") CommandType commandType,
                        @Param("status") CommandStatus status);

        // ========================================================
        // E. Expired pending command candidates
        // ========================================================

        @Query("""
                        SELECT c.id
                        FROM Command c
                        WHERE c.status = :status
                          AND c.expiresAt <= :now
                        ORDER BY
                            c.expiresAt ASC,
                            c.id ASC
                        """)
        List<UUID> findExpiredCommandCandidateIds(
                        @Param("status") CommandStatus status,
                        @Param("now") Instant now,
                        Pageable pageable);

        // ========================================================
        // F. Reconciliation candidates
        // ========================================================

        @Query("""
                        SELECT c.id
                        FROM Command c
                        WHERE c.status = :status
                        ORDER BY
                            c.updatedAt ASC,
                            c.id ASC
                        """)
        List<UUID> findReconciliationCandidateIds(
                        @Param("status") CommandStatus status,
                        Pageable pageable);

        // ========================================================
        // Pending command recovery ownership
        // ========================================================

        /**
         * Resolves command ownership without loading
         * a managed command entity or acquiring a row lock.
         *
         * Ownership must be revalidated after locking.
         */
        @Query("""
                        SELECT c.nodeId
                        FROM Command c
                        WHERE c.id = :commandId
                        """)
        Optional<UUID> findNodeIdByCommandId(
                        @Param("commandId") UUID commandId);

        // ========================================================
        // Keyset pagination for expired pending commands
        // ========================================================

        @Query("""
                        SELECT new
                            com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate(
                                c.id,
                                c.expiresAt
                            )
                        FROM Command c
                        WHERE c.status = :status
                          AND c.expiresAt <= :cutoff
                        ORDER BY
                            c.expiresAt ASC,
                            c.id ASC
                        """)
        List<CommandRecoveryCandidate> findFirstExpiredCommandPage(
                        @Param("status") CommandStatus status,
                        @Param("cutoff") Instant cutoff,
                        Pageable pageable);

        @Query("""
                        SELECT new
                            com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate(
                                c.id,
                                c.expiresAt
                            )
                        FROM Command c
                        WHERE c.status = :status
                          AND c.expiresAt <= :cutoff
                          AND (
                                c.expiresAt > :afterDeadline
                                OR (
                                    c.expiresAt = :afterDeadline
                                    AND c.id > :afterId
                                )
                          )
                        ORDER BY
                            c.expiresAt ASC,
                            c.id ASC
                        """)
        List<CommandRecoveryCandidate> findNextExpiredCommandPage(
                        @Param("status") CommandStatus status,
                        @Param("cutoff") Instant cutoff,
                        @Param("afterDeadline") Instant afterDeadline,
                        @Param("afterId") UUID afterId,
                        Pageable pageable);
}