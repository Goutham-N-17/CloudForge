package com.cloudforge.controlplane.deployment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable container specification of an application.
 *
 * A changed image, limit or port requires a new release.
 */
@Entity
@Table(name = "releases")
public class Release {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false, updatable = false)
    private Application application;

    @Column(name = "release_number", nullable = false, updatable = false)
    private int releaseNumber;

    @Column(name = "image", nullable = false, updatable = false, length = 255)
    private String image;

    @Column(name = "cpu_millicores", nullable = false, updatable = false)
    private int cpuMillicores;

    @Column(name = "memory_mib", nullable = false, updatable = false)
    private long memoryMib;

    @Column(name = "host_port", updatable = false)
    private Integer hostPort;

    @Column(name = "container_port", updatable = false)
    private Integer containerPort;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Release() {
        // Required by JPA.
    }

    /**
     * Creates a release. Ports are either both present or both
     * null when the container publishes no port.
     */
    public Release(
            Application application,
            int releaseNumber,
            String image,
            int cpuMillicores,
            long memoryMib,
            Integer hostPort,
            Integer containerPort,
            Instant createdAt
    ) {
        if (releaseNumber <= 0) {
            throw new IllegalArgumentException(
                    "Release number must be positive"
            );
        }

        if (cpuMillicores <= 0 || memoryMib <= 0) {
            throw new IllegalArgumentException(
                    "Release resources must be positive"
            );
        }

        if ((hostPort == null) != (containerPort == null)) {
            throw new IllegalArgumentException(
                    "A published port requires both port numbers"
            );
        }

        this.id = UUID.randomUUID();
        this.application = Objects.requireNonNull(
                application,
                "application"
        );
        this.releaseNumber = releaseNumber;
        this.image = Objects.requireNonNull(image, "image");
        this.cpuMillicores = cpuMillicores;
        this.memoryMib = memoryMib;
        this.hostPort = hostPort;
        this.containerPort = containerPort;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public UUID getId() {
        return id;
    }

    public Application getApplication() {
        return application;
    }

    public int getReleaseNumber() {
        return releaseNumber;
    }

    public String getImage() {
        return image;
    }

    public int getCpuMillicores() {
        return cpuMillicores;
    }

    public long getMemoryMib() {
        return memoryMib;
    }

    public Integer getHostPort() {
        return hostPort;
    }

    public Integer getContainerPort() {
        return containerPort;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
