package com.cloudforge.controlplane.deployment.repository;

import com.cloudforge.controlplane.deployment.entity.Release;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReleaseRepository
        extends JpaRepository<Release, UUID> {

    Optional<Release>
            findFirstByApplication_IdOrderByReleaseNumberDesc(
                    UUID applicationId
            );
}
