package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Deployment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface DeploymentRepository
        extends JpaRepository<Deployment, UUID> {

    Optional<Deployment> findByIdempotencyKey(
            UUID idempotencyKey
    );
}
