package com.cloudforge.controlplane.node.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "node_metrics")
public class NodeMetric {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "node_id", nullable = false, updatable = false)
    private Node node;

    @Column(name = "registration_epoch", nullable = false, updatable = false)
    private long registrationEpoch;

    @Column(name = "heartbeat_sequence", nullable = false, updatable = false)
    private long heartbeatSequence;

    @Column(name = "cpu_usage_percent", nullable = false, updatable = false)
    private double cpuUsagePercent;

    @Column(name = "memory_used_mib", nullable = false, updatable = false)
    private long memoryUsedMib;

    @Column(name = "memory_capacity_mib", nullable = false, updatable = false)
    private long memoryCapacityMib;

    @Column(name = "disk_free_mib", updatable = false)
    private Long diskFreeMib;

    @Column(name = "disk_capacity_mib", updatable = false)
    private Long diskCapacityMib;

    @Column(name = "running_workloads", nullable = false, updatable = false)
    private int runningWorkloads;

    @Column(name = "cpu_capacity_millicores", nullable = false, updatable = false)
    private int cpuCapacityMillicores;

    @Column(name = "sampled_at", nullable = false, updatable = false)
    private Instant sampledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected NodeMetric() {
        // Required by JPA.
    }

    public NodeMetric(
            Node node,
            long registrationEpoch,
            long heartbeatSequence,
            double cpuUsagePercent,
            long memoryUsedMib,
            long memoryCapacityMib,
            Long diskFreeMib,
            Long diskCapacityMib,
            int runningWorkloads,
            int cpuCapacityMillicores,
            Instant sampledAt,
            Instant createdAt
    ) {

        this.node = Objects.requireNonNull(node, "node");

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (heartbeatSequence <= 0) {
            throw new IllegalArgumentException(
                    "Heartbeat sequence must be positive"
            );
        }

        if (!Double.isFinite(cpuUsagePercent)
                || cpuUsagePercent < 0
                || cpuUsagePercent > 100) {
            throw new IllegalArgumentException(
                    "CPU usage must be between 0 and 100"
            );
        }

        if (memoryCapacityMib <= 0) {
            throw new IllegalArgumentException(
                    "Memory capacity must be positive"
            );
        }

        if (memoryUsedMib < 0
                || memoryUsedMib > memoryCapacityMib) {
            throw new IllegalArgumentException(
                    "Memory usage must be within capacity"
            );
        }

        if (diskCapacityMib != null && diskCapacityMib <= 0) {
            throw new IllegalArgumentException(
                    "Disk capacity must be positive"
            );
        }

        if (diskFreeMib != null && diskFreeMib < 0) {
            throw new IllegalArgumentException(
                    "Free disk space cannot be negative"
            );
        }

        if (diskFreeMib != null
                && diskCapacityMib != null
                && diskFreeMib > diskCapacityMib) {
            throw new IllegalArgumentException(
                    "Free disk space cannot exceed capacity"
            );
        }

        if (runningWorkloads < 0) {
            throw new IllegalArgumentException(
                    "Running workload count cannot be negative"
            );
        }

        if (cpuCapacityMillicores <= 0) {
            throw new IllegalArgumentException(
                    "CPU capacity must be positive"
            );
        }

        this.registrationEpoch = registrationEpoch;
        this.heartbeatSequence = heartbeatSequence;
        this.cpuUsagePercent = cpuUsagePercent;
        this.memoryUsedMib = memoryUsedMib;
        this.memoryCapacityMib = memoryCapacityMib;
        this.diskFreeMib = diskFreeMib;
        this.diskCapacityMib = diskCapacityMib;
        this.runningWorkloads = runningWorkloads;
        this.cpuCapacityMillicores = cpuCapacityMillicores;

        this.sampledAt = Objects.requireNonNull(
                sampledAt, "sampledAt"
        );

        this.createdAt = Objects.requireNonNull(
                createdAt, "createdAt"
        );

        if (this.createdAt.isBefore(this.sampledAt)) {
            throw new IllegalArgumentException(
                    "Creation time cannot precede sample time"
            );
        }
    }

    public double getMemoryUsagePercent() {
        return ((double) memoryUsedMib
                / memoryCapacityMib) * 100.0;
    }

    public Double getDiskUsagePercent() {

        if (diskCapacityMib == null || diskFreeMib == null) {
            return null;
        }

        long usedDiskMib = diskCapacityMib - diskFreeMib;

        return ((double) usedDiskMib
                / diskCapacityMib) * 100.0;
    }

    public Long getId() {
        return id;
    }

    public Node getNode() {
        return node;
    }

    public long getRegistrationEpoch() {
        return registrationEpoch;
    }

    public long getHeartbeatSequence() {
        return heartbeatSequence;
    }

    public double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public long getMemoryUsedMib() {
        return memoryUsedMib;
    }

    public long getMemoryCapacityMib() {
        return memoryCapacityMib;
    }

    public Long getDiskFreeMib() {
        return diskFreeMib;
    }

    public Long getDiskCapacityMib() {
        return diskCapacityMib;
    }

    public int getRunningWorkloads() {
        return runningWorkloads;
    }

    public int getCpuCapacityMillicores() {
        return cpuCapacityMillicores;
    }

    public Instant getSampledAt() {
        return sampledAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}