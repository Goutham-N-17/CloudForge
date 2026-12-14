package com.cloudforge.controlplane.workload.entity;

import com.cloudforge.common.enums.WorkloadState;

import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only record of an accepted workload state change.
 */
@Entity
@Table(name = "workload_events")
public class WorkloadEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "workload_id", nullable = false, updatable = false)
    private UUID workloadId;

    @Column(name = "generation", nullable = false, updatable = false)
    private long generation;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, updatable = false, length = 20)
    private WorkloadEventSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "observed_state", nullable = false, updatable = false, length = 20)
    private WorkloadState observedState;

    @Column(name = "runtime_id", updatable = false, length = 64)
    private String runtimeId;

    @Column(name = "exit_code", updatable = false)
    private Integer exitCode;

    @Column(name = "registration_epoch", nullable = false, updatable = false)
    private long registrationEpoch;

    @Column(name = "report_sequence", nullable = false, updatable = false)
    private long reportSequence;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected WorkloadEvent() {
        // Required by JPA.
    }

    /**
     * Copies the current observation of a workload.
     */
    public WorkloadEvent(
            Workload workload,
            WorkloadEventSource source
    ) {
        Objects.requireNonNull(workload, "workload");

        if (workload.getObservedState() == null) {
            throw new IllegalArgumentException(
                    "Workload has no observation to record"
            );
        }

        this.workloadId = workload.getId();
        this.generation = workload.getGeneration();
        this.source = Objects.requireNonNull(source, "source");
        this.observedState = workload.getObservedState();
        this.runtimeId = workload.getRuntimeId();
        this.exitCode = workload.getExitCode();
        this.registrationEpoch = workload.getObservedEpoch();
        this.reportSequence = workload.getObservedSequence();
        this.recordedAt = workload.getObservedAt();
    }

    public Long getId() {
        return id;
    }

    public UUID getWorkloadId() {
        return workloadId;
    }

    public long getGeneration() {
        return generation;
    }

    public WorkloadEventSource getSource() {
        return source;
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

    public long getRegistrationEpoch() {
        return registrationEpoch;
    }

    public long getReportSequence() {
        return reportSequence;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
