package com.cloudforge.controlplane.provisioning.repository;

import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Every query of a caller contains the project, so that a row of
 * another project is not found rather than refused. The queries of
 * the provisioning worker do not.
 */
public interface ManagedDatabaseRepository
        extends JpaRepository<ManagedDatabase, UUID> {

    Optional<ManagedDatabase> findByIdAndProject_Id(
            UUID id,
            UUID projectId
    );

    Optional<ManagedDatabase> findByProject_IdAndIdempotencyKey(
            UUID projectId,
            UUID idempotencyKey
    );

    boolean existsByProject_IdAndNameAndStatusNot(
            UUID projectId,
            String name,
            ManagedDatabaseStatus status
    );

    long countByProject_IdAndStatusNot(
            UUID projectId,
            ManagedDatabaseStatus status
    );

    List<ManagedDatabase> findByProject_IdOrderByCreatedAtAscIdAsc(
            UUID projectId,
            Limit limit
    );

    /**
     * Due work: requested, retried or interrupted provisionings and
     * deletions. The operation of an attempt in progress is due when
     * its time ran out.
     */
    @Query(value = """
            SELECT *
            FROM managed_databases
            WHERE status IN ('REQUESTED', 'PROVISIONING', 'DELETING')
              AND next_attempt_at <= :now
            ORDER BY next_attempt_at, id
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<ManagedDatabase> findWork(@Param("now") Instant now);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM managed_databases
                WHERE status IN ('REQUESTED', 'PROVISIONING', 'DELETING')
                  AND next_attempt_at <= :now
            )
            """, nativeQuery = true)
    boolean existsWork(@Param("now") Instant now);

    /** Every managed database with its project, for reconciliation. */
    @Query("SELECT d FROM ManagedDatabase d JOIN FETCH d.project")
    List<ManagedDatabase> findAllWithProject();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM ManagedDatabase d WHERE d.id = :id")
    Optional<ManagedDatabase> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            SELECT d
            FROM ManagedDatabase d
            WHERE d.project.id = :projectId
              AND (
                  d.createdAt > :createdAt
                  OR (d.createdAt = :createdAt AND d.id > :id)
              )
            ORDER BY d.createdAt, d.id
            """)
    List<ManagedDatabase> findPageAfter(
            @Param("projectId") UUID projectId,
            @Param("createdAt") Instant createdAt,
            @Param("id") UUID id,
            Limit limit
    );
}
