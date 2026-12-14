package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository
        extends JpaRepository<Project, UUID> {

    Optional<Project> findByName(String name);
}
