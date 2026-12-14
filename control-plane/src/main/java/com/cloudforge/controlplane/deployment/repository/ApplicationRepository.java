package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Application;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository
        extends JpaRepository<Application, UUID> {

    Optional<Application> findByProject_IdAndName(
            UUID projectId,
            String name
    );
}
