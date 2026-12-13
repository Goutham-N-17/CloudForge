package com.cloudforge.controlplane.command.repository;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.dto.CommandRecoveryOwnership;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommandAttemptRepository
        extends JpaRepository<CommandAttempt, UUID> {

    // ========================================================
    // A. Attempt identity and ownership
    // ========================================================

    Optional<CommandAttempt> findByIdAndCommandId(
            UUID id,
            UUID commandId);

    Optional<CommandAttempt> findByCommandIdAndAttemptNumber(
            UUID commandId,
            int attemptNumber);

    // ========================================================
    // B. Execution history
    // ========================================================

    List<CommandAttempt> findAllByCommandIdOrderByAttemptNumberAsc(
            UUID commandId);

    Optional<CommandAttempt> findFirstByCommandIdOrderByAttemptNumberDesc(
            UUID commandId);

    long countByCommandId(
            UUID commandId);

    long countByCommandIdAndStatus(
            UUID commandId,
            CommandAttemptStatus status);

    // ========================================================
    // C. Active execution attempt
    // ========================================================

    @Query("""
            SELECT a
            FROM CommandAttempt a
            WHERE a.commandId = :commandId
              AND a.status =
                  com.cloudforge.common.enums.CommandAttemptStatus.CLAIMED
            """)
    Optional<CommandAttempt> findActiveAttempt(
            @Param("commandId") UUID commandId);

    boolean existsByCommandIdAndStatus(
            UUID commandId,
            CommandAttemptStatus status);

    // ========================================================
    // D. Transactional attempt locking
    // ========================================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM CommandAttempt a
            WHERE a.id = :attemptId
            """)
    Optional<CommandAttempt> findByIdForUpdate(
            @Param("attemptId") UUID attemptId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM CommandAttempt a
            WHERE a.id = :attemptId
              AND a.commandId = :commandId
            """)
    Optional<CommandAttempt> findByIdAndCommandIdForUpdate(
            @Param("attemptId") UUID attemptId,
            @Param("commandId") UUID commandId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM CommandAttempt a
            WHERE a.commandId = :commandId
              AND a.status =
                  com.cloudforge.common.enums.CommandAttemptStatus.CLAIMED
            """)
    Optional<CommandAttempt> findActiveAttemptForUpdate(
            @Param("commandId") UUID commandId);

    // ========================================================
    // E. Expired lease candidate selection
    // ========================================================

    @Query("""
            SELECT a.id
            FROM CommandAttempt a
            WHERE a.status = :status
              AND a.leaseExpiresAt <= :now
            ORDER BY
                a.leaseExpiresAt ASC,
                a.id ASC
            """)
    List<UUID> findExpiredLeaseCandidateIds(
            @Param("status") CommandAttemptStatus status,
            @Param("now") Instant now,
            Pageable pageable);

    // ========================================================
    // F. Recovery ownership resolution
    // ========================================================

    /**
     * Resolves the owning node and command without
     * acquiring lifecycle locks or loading full entities.
     *
     * The returned identifiers must be revalidated
     * after acquiring transactional database locks.
     */
    @Query("""
            SELECT new com.cloudforge.controlplane.command.dto.CommandRecoveryOwnership(
                c.nodeId,
                c.id,
                a.id
            )
            FROM CommandAttempt a, Command c
            WHERE a.id = :attemptId
              AND a.commandId = c.id
            """)
    Optional<CommandRecoveryOwnership> findRecoveryOwnership(
            @Param("attemptId") UUID attemptId
    );

        // ========================================================
    // Keyset pagination for expired execution leases
    // ========================================================

    @Query("""
            SELECT new
                com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate(
                    a.id,
                    a.leaseExpiresAt
                )
            FROM CommandAttempt a
            WHERE a.status = :status
              AND a.leaseExpiresAt <= :cutoff
            ORDER BY
                a.leaseExpiresAt ASC,
                a.id ASC
            """)
    List<CommandRecoveryCandidate> findFirstExpiredLeasePage(
            @Param("status") CommandAttemptStatus status,
            @Param("cutoff") Instant cutoff,
            Pageable pageable
    );

    @Query("""
            SELECT new
                com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate(
                    a.id,
                    a.leaseExpiresAt
                )
            FROM CommandAttempt a
            WHERE a.status = :status
              AND a.leaseExpiresAt <= :cutoff
              AND (
                    a.leaseExpiresAt > :afterDeadline
                    OR (
                        a.leaseExpiresAt = :afterDeadline
                        AND a.id > :afterId
                    )
              )
            ORDER BY
                a.leaseExpiresAt ASC,
                a.id ASC
            """)
    List<CommandRecoveryCandidate> findNextExpiredLeasePage(
            @Param("status") CommandAttemptStatus status,
            @Param("cutoff") Instant cutoff,
            @Param("afterDeadline") Instant afterDeadline,
            @Param("afterId") UUID afterId,
            Pageable pageable
    );

}