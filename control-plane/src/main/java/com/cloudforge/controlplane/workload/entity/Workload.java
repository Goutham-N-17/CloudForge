package com.cloudforge.controlplane.workload.entity;

import com.cloudforge.common.enums.WorkloadState;

import com.cloudforge.controlplane.deployment.entity.Deployment;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One container placed on one node.
 *
 * The desired state belongs to the Control Plane. The observed
 * state is only what the Node Agent last reported, and stays
 * null until the first accepted report.
 */
@Entity
@Table(name = "workloads")
public class Workload {

    public static final long FIRST_GENERATION = 1L;

    // ========================================================
    // A. Identity and placement
    // ========================================================

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deployment_id", nullable = false, updatable = false)
    private Deployment deployment;

    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    @Column(name = "generation", nullable = false)
    private long generation;

    // ========================================================
    // B. Desired state
    // ========================================================

    @Enumerated(EnumType.STRING)
    @Column(name = "desired_state", nullable = false, length = 20)
    private DesiredWorkloadState desiredState;

    // ========================================================
    // C. Observed state
    // ========================================================

    @Enumerated(EnumType.STRING)
    @Column(name = "observed_state", length = 20)
    private WorkloadState observedState;

    @Column(name = "runtime_id", length = 64)
    private String runtimeId;

    @Column(name = "exit_code")
    private Integer exitCode;

    @Column(name = "observed_epoch")
    private Long observedEpoch;

    @Column(name = "observed_sequence")
    private Long observedSequence;

    @Column(name = "observed_at")
    private Instant observedAt;

    // ========================================================
    // D. Auditing and concurrency
    // ========================================================

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected Workload() {
        // Required by JPA.
    }

    /**
     * Creates a workload that is expected to run.
     */
    public Workload(
            Deployment deployment,
            UUID nodeId,
            Instant createdAt
    ) {
        this.id = UUID.randomUUID();
        this.deployment = Objects.requireNonNull(
                deployment,
                "deployment"
        );
        this.nodeId = Objects.requireNonNull(nodeId, "nodeId");
        this.generation = FIRST_GENERATION;
        this.desiredState = DesiredWorkloadState.RUNNING;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = createdAt;
    }

    // ========================================================
    // E. Changes
    // ========================================================

    public void requestState(
            DesiredWorkloadState state,
            Instant now
    ) {
        this.desiredState = Objects.requireNonNull(state, "state");
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /**
     * Stores an observation reported by the Agent.
     *
     * The caller checked node, epoch, sequence and generation.
     *
     * @return whether state, container or exit code changed,
     *         which is worth an event
     */
    public boolean observe(
            WorkloadState state,
            String runtimeId,
            Integer exitCode,
            long epoch,
            long sequence,
            Instant now
    ) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(now, "now");

        boolean changed = observedState != state
                || !Objects.equals(this.runtimeId, runtimeId)
                || !Objects.equals(this.exitCode, exitCode);

        this.observedState = state;
        this.runtimeId = runtimeId;
        this.exitCode = exitCode;
        this.observedEpoch = epoch;
        this.observedSequence = sequence;
        this.observedAt = now;
        this.updatedAt = now;

        return changed;
    }

    // ========================================================
    // F. Accessors
    // ========================================================

    public UUID getId() {
        return id;
    }

    public Deployment getDeployment() {
        return deployment;
    }

    public UUID getNodeId() {
        return nodeId;
    }

    public long getGeneration() {
        return generation;
    }

    public DesiredWorkloadState getDesiredState() {
        return desiredState;
    }

    public WorkloadState getObservedState() {
        return observedState;
    }

    public String getRuntimeId() {
        return runtimeId;
    }

    public Integer getExitCode() {
        return exitCode;
    }

    public Long getObservedEpoch() {
        return observedEpoch;
    }

    public Long getObservedSequence() {
        return observedSequence;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
