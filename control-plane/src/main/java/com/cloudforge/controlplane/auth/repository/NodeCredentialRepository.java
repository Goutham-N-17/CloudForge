package com.cloudforge.controlplane.auth.repository;

import com.cloudforge.controlplane.auth.entity.NodeCredential;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NodeCredentialRepository
        extends JpaRepository<NodeCredential, UUID> {

    // ========================================================
    // A. Credential identity
    // ========================================================

    Optional<NodeCredential> findByCredentialHash(
            String credentialHash
    );

    boolean existsByCredentialHash(
            String credentialHash
    );

    // ========================================================
    // B. Authentication queries
    // ========================================================

    @Query("""
            SELECT c
            FROM NodeCredential c
            JOIN FETCH c.node
            WHERE c.credentialHash = :credentialHash
              AND c.revokedAt IS NULL
            """)
    Optional<NodeCredential> findActiveByCredentialHash(
            @Param("credentialHash") String credentialHash
    );

    // ========================================================
    // C. Active credential management
    // ========================================================

    Optional<NodeCredential> findByNode_IdAndRevokedAtIsNull(
            UUID nodeId
    );

    boolean existsByNode_IdAndRevokedAtIsNull(
            UUID nodeId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c
            FROM NodeCredential c
            WHERE c.node.id = :nodeId
              AND c.revokedAt IS NULL
            """)
    Optional<NodeCredential> findActiveByNodeIdForUpdate(
            @Param("nodeId") UUID nodeId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c
            FROM NodeCredential c
            WHERE c.id = :credentialId
            """)
    Optional<NodeCredential> findByIdForUpdate(
            @Param("credentialId") UUID credentialId
    );

    // ========================================================
    // D. Credential history and auditing
    // ========================================================

    Page<NodeCredential> findByNode_IdOrderByCreatedAtDescIdDesc(
            UUID nodeId,
            Pageable pageable
    );

    long countByNode_Id(UUID nodeId);

    long countByNode_IdAndRevokedAtIsNotNull(
            UUID nodeId
    );

    long countByRevokedAtIsNull();

    // ========================================================
    // E. Atomic usage timestamp updates
    // ========================================================

    @Modifying
    @Query("""
            UPDATE NodeCredential c
            SET c.lastUsedAt = :now
            WHERE c.id = :credentialId
              AND c.revokedAt IS NULL
              AND c.createdAt <= :now
              AND (
                  c.lastUsedAt IS NULL
                  OR c.lastUsedAt <= :cutoff
              )
              AND (
                  c.lastUsedAt IS NULL
                  OR c.lastUsedAt < :now
              )
            """)
    int updateLastUsedIfDue(
            @Param("credentialId") UUID credentialId,
            @Param("now") Instant now,
            @Param("cutoff") Instant cutoff
    );
}