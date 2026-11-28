package com.cloudforge.controlplane.auth.repository;

import com.cloudforge.controlplane.auth.entity.EnrollmentToken;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EnrollmentTokenRepository
        extends JpaRepository<EnrollmentToken, UUID> {

    // ========================================================
    // A. Token identity and lookup
    // ========================================================

    Optional<EnrollmentToken> findByTokenHash(String tokenHash);

    boolean existsByTokenHash(String tokenHash);

    // ========================================================
    // B. Transactional token consumption
    // ========================================================

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t
            FROM EnrollmentToken t
            WHERE t.tokenHash = :tokenHash
            """)
    Optional<EnrollmentToken> findByHashForUpdate(
            @Param("tokenHash") String tokenHash
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t
            FROM EnrollmentToken t
            WHERE t.id = :tokenId
            """)
    Optional<EnrollmentToken> findByIdForUpdate(
            @Param("tokenId") UUID tokenId
    );

    // ========================================================
    // C. Active enrollment tokens
    // ========================================================

    @Query("""
            SELECT t
            FROM EnrollmentToken t
            WHERE t.consumedAt IS NULL
              AND t.revokedAt IS NULL
              AND t.createdAt <= :now
              AND t.expiresAt > :now
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    Page<EnrollmentToken> findUsableTokens(
            @Param("now") Instant now,
            Pageable pageable
    );

    @Query("""
            SELECT COUNT(t)
            FROM EnrollmentToken t
            WHERE t.consumedAt IS NULL
              AND t.revokedAt IS NULL
              AND t.createdAt <= :now
              AND t.expiresAt > :now
            """)
    long countUsableTokens(
            @Param("now") Instant now
    );

    // ========================================================
    // D. Expired token queries
    // ========================================================

    @Query("""
            SELECT t
            FROM EnrollmentToken t
            WHERE t.consumedAt IS NULL
              AND t.revokedAt IS NULL
              AND t.expiresAt <= :now
            ORDER BY t.expiresAt ASC, t.id ASC
            """)
    Page<EnrollmentToken> findExpiredUnusedTokens(
            @Param("now") Instant now,
            Pageable pageable
    );

    // ========================================================
    // E. Registration auditing
    // ========================================================

    Optional<EnrollmentToken> findByConsumedByNode_Id(
            UUID nodeId
    );

    long countByConsumedAtIsNotNull();

    long countByRevokedAtIsNotNull();
}