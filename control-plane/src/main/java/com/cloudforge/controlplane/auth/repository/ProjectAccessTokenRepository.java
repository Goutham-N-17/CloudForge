package com.cloudforge.controlplane.auth.repository;

import com.cloudforge.controlplane.auth.entity.ProjectAccessToken;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectAccessTokenRepository
        extends JpaRepository<ProjectAccessToken, UUID> {

    @Query("""
            SELECT t
            FROM ProjectAccessToken t
            JOIN FETCH t.project
            WHERE t.tokenHash = :tokenHash
            """)
    Optional<ProjectAccessToken> findByTokenHash(
            @Param("tokenHash") String tokenHash
    );

    Optional<ProjectAccessToken> findByIdAndProject_Name(
            UUID id,
            String projectName
    );

    @Query("""
            SELECT t
            FROM ProjectAccessToken t
            WHERE t.project.id = :projectId
              AND t.revokedAt IS NULL
              AND t.expiresAt > :now
            ORDER BY t.createdAt, t.id
            """)
    List<ProjectAccessToken> findActive(
            @Param("projectId") UUID projectId,
            @Param("now") Instant now
    );
}
