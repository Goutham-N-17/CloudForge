package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Application;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository
        extends JpaRepository<Application, UUID> {

    Optional<Application> findByProject_IdAndName(
            UUID projectId,
            String name
    );

    /**
     * Inserts an application unless its project already has one
     * with the same name.
     */
    @Modifying
    @Query(value = """
            INSERT INTO applications (
                id, project_id, name, created_at
            )
            VALUES (:id, :projectId, :name, :createdAt)
            ON CONFLICT (project_id, name) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(
            @Param("id") UUID id,
            @Param("projectId") UUID projectId,
            @Param("name") String name,
            @Param("createdAt") Instant createdAt
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM Application a
            WHERE a.project.id = :projectId
              AND a.name = :name
            """)
    Optional<Application> findByNameForUpdate(
            @Param("projectId") UUID projectId,
            @Param("name") String name
    );
}
