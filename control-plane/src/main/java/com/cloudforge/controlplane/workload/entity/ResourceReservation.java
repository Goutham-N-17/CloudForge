package com.cloudforge.controlplane.workload.entity;

import com.cloudforge.controlplane.workload.domain.ReservationStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Node capacity and port held by one workload.
 *
 * A workload may have several reservations over time, but the
 * database permits only one that is active.
 */
@Entity
@Table(name = "resource_reservations")
public class ResourceReservation {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "workload_id", nullable = false, updatable = false)
    private UUID workloadId;

    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    @Column(name = "cpu_millicores", nullable = false, updatable = false)
    private int cpuMillicores;

    @Column(name = "memory_mib", nullable = false, updatable = false)
    private long memoryMib;

    @Column(name = "host_port", updatable = false)
    private Integer hostPort;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReservationStatus status;

    @Column(name = "reserved_at", nullable = false, updatable = false)
    private Instant reservedAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ResourceReservation() {
        // Required by JPA.
    }

    public ResourceReservation(
            UUID workloadId,
            UUID nodeId,
            int cpuMillicores,
            long memoryMib,
            Integer hostPort,
            Instant reservedAt
    ) {
        if (cpuMillicores <= 0 || memoryMib <= 0) {
            throw new IllegalArgumentException(
                    "Reserved resources must be positive"
            );
        }

        this.id = UUID.randomUUID();
        this.workloadId = Objects.requireNonNull(
                workloadId,
                "workloadId"
        );
        this.nodeId = Objects.requireNonNull(nodeId, "nodeId");
        this.cpuMillicores = cpuMillicores;
        this.memoryMib = memoryMib;
        this.hostPort = hostPort;
        this.status = ReservationStatus.ACTIVE;
        this.reservedAt = Objects.requireNonNull(
                reservedAt,
                "reservedAt"
        );
    }

    /**
     * Releases the reservation once.
     *
     * @return false if it was already released, in which case
     *         the original release time is kept
     */
    public boolean release(Instant now) {

        if (status == ReservationStatus.RELEASED) {
            return false;
        }

        if (now.isBefore(reservedAt)) {
            throw new IllegalArgumentException(
                    "Release cannot precede the reservation"
            );
        }

        status = ReservationStatus.RELEASED;
        releasedAt = now;

        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkloadId() {
        return workloadId;
    }

    public UUID getNodeId() {
        return nodeId;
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

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getReservedAt() {
        return reservedAt;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }
}
