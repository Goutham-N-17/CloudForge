package com.cloudforge.controlplane.deployment.entity;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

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
     * Creates a release.
     *
     * @param port published port, or null when the container is
     *             not reachable from the node
     */
    public Release(
            Application application,
            int releaseNumber,
            ImageReference image,
            ResourceLimits limits,
            PortMapping port,
            Instant createdAt
    ) {
        if (releaseNumber <= 0) {
            throw new IllegalArgumentException(
                    "Release number must be positive"
            );
        }

        this.id = UUID.randomUUID();
        this.application = Objects.requireNonNull(
                application,
                "application"
        );
        this.releaseNumber = releaseNumber;
        this.image = image.value();
        this.cpuMillicores = limits.cpuMillicores();
        this.memoryMib = limits.memoryMib();
        this.hostPort = port == null ? null : port.hostPort();
        this.containerPort =
                port == null ? null : port.containerPort();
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

    public ResourceLimits getLimits() {
        return new ResourceLimits(cpuMillicores, memoryMib);
    }

    /** Returns the published port, or null for none. */
    public PortMapping getPort() {
        return hostPort == null
                ? null
                : new PortMapping(hostPort, containerPort);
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
