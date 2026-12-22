package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Project;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository
        extends JpaRepository<Project, UUID> {

    Optional<Project> findByName(String name);

    /**
     * Locks a project against other changes of what it owns.
     *
     * The lock does not block new rows that refer to the project,
     * such as applications.
     */
    @Query(value = """
            SELECT *
            FROM projects
            WHERE name = :name
            FOR NO KEY UPDATE
            """, nativeQuery = true)
    Optional<Project> findByNameForNoKeyUpdate(
            @Param("name") String name
    );

    /**
     * Inserts a project unless the name already exists.
     */
    @Modifying
    @Query(value = """
            INSERT INTO projects (id, name, created_at)
            VALUES (:id, :name, :createdAt)
            ON CONFLICT (name) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(
            @Param("id") UUID id,
            @Param("name") String name,
            @Param("createdAt") Instant createdAt
    );
}
