package com.cloudforge.controlplane.node.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "nodes")
public class Node {

    // ========================================================
    // A. Node identity
    // ========================================================

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "node_name", nullable = false, length = 128)
    private String nodeName;

    @Column(name = "hostname", nullable = false, length = 255)
    private String hostname;

    // ========================================================
    // B. System information
    // ========================================================

    @Column(name = "platform", nullable = false, length = 50)
    private String platform;

    @Column(name = "architecture", nullable = false, length = 50)
    private String architecture;

    @Column(name = "os_version", length = 128)
    private String osVersion;

    @Column(name = "agent_version", nullable = false, length = 50)
    private String agentVersion;

    // ========================================================
    // C. Resource capacity
    // ========================================================

    @Column(name = "cpu_capacity_millicores", nullable = false)
    private int cpuCapacityMillicores;

    @Column(name = "memory_capacity_mib", nullable = false)
    private long memoryCapacityMib;

    @Column(name = "disk_capacity_mib")
    private Long diskCapacityMib;

    // ========================================================
    // D. Latest resource utilization
    // ========================================================

    @Column(name = "cpu_usage_percent")
    private Double cpuUsagePercent;

    @Column(name = "memory_used_mib")
    private Long memoryUsedMib;

    @Column(name = "disk_free_mib")
    private Long diskFreeMib;

    @Column(name = "running_workloads")
    private Integer runningWorkloads;

    // ========================================================
    // E. Lifecycle and heartbeat management
    // ========================================================

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NodeStatus status;

    @Column(name = "registration_epoch", nullable = false)
    private long registrationEpoch;

    @Column(name = "last_heartbeat_sequence", nullable = false)
    private long lastHeartbeatSequence;

    @Column(name = "last_heartbeat_at")
    private Instant lastHeartbeatAt;

    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt;

    @Column(name = "last_inventory_at")
    private Instant lastInventoryAt;

    @Column(name = "last_report_sequence", nullable = false)
    private long lastReportSequence;

    @Column(name = "reconciliation_required", nullable = false)
    private boolean reconciliationRequired;

    // ========================================================
    // F. Audit and concurrency
    // ========================================================

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "removed_at")
    private Instant removedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    // ========================================================
    // G. Constructors
    // ========================================================

    protected Node() {
        // Required by JPA.
    }

    public Node(
            String nodeName,
            String hostname,
            String platform,
            String architecture,
            String osVersion,
            String agentVersion,
            int cpuCapacityMillicores,
            long memoryCapacityMib,
            Long diskCapacityMib,
            Instant now) {

        this.nodeName = requireText(nodeName, "nodeName", 128);
        this.hostname = requireText(hostname, "hostname", 255);
        this.platform = requireText(platform, "platform", 50);
        this.architecture = requireText(
                architecture, "architecture", 50);

        if (osVersion != null && osVersion.length() > 128) {
            throw new IllegalArgumentException(
                    "osVersion cannot exceed 128 characters");
        }

        this.osVersion = osVersion;

        this.agentVersion = requireText(
                agentVersion, "agentVersion", 50);

        if (cpuCapacityMillicores <= 0) {
            throw new IllegalArgumentException(
                    "CPU capacity must be positive");
        }

        if (memoryCapacityMib <= 0) {
            throw new IllegalArgumentException(
                    "Memory capacity must be positive");
        }

        if (diskCapacityMib != null && diskCapacityMib <= 0) {
            throw new IllegalArgumentException(
                    "Disk capacity must be positive when provided");
        }

        this.cpuCapacityMillicores = cpuCapacityMillicores;
        this.memoryCapacityMib = memoryCapacityMib;
        this.diskCapacityMib = diskCapacityMib;

        Instant timestamp = Objects.requireNonNull(now, "now");

        this.status = NodeStatus.REGISTERING;
        this.registrationEpoch = 1L;
        this.lastHeartbeatSequence = 0L;
        this.reconciliationRequired = true;

        this.createdAt = timestamp;
        this.updatedAt = timestamp;
        this.statusChangedAt = timestamp;
    }

    // ========================================================
    // H. Domain methods
    // ========================================================

    public boolean isSchedulable() {

        return status == NodeStatus.READY
                && !reconciliationRequired;
    }

    public boolean isRemoved() {
        return status == NodeStatus.REMOVED;
    }

    public boolean isNewerHeartbeat(
            long incomingEpoch,
            long incomingSequence) {
        return incomingEpoch == registrationEpoch
                && incomingSequence > lastHeartbeatSequence;
    }

    // ========================================================
    // I. Validation helpers
    // ========================================================

    private static String requireText(
            String value,
            String fieldName,
            int maxLength) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    fieldName + " must not be blank");
        }

        String normalized = value.strip();

        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(
                    fieldName + " cannot exceed "
                            + maxLength + " characters");
        }

        return normalized;
    }

    // ========================================================
    // J. Getters
    // ========================================================

    public UUID getId() {
        return id;
    }

    public String getNodeName() {
        return nodeName;
    }

    public String getHostname() {
        return hostname;
    }

    public String getPlatform() {
        return platform;
    }

    public String getArchitecture() {
        return architecture;
    }

    public String getOsVersion() {
        return osVersion;
    }

    public String getAgentVersion() {
        return agentVersion;
    }

    public int getCpuCapacityMillicores() {
        return cpuCapacityMillicores;
    }

    public long getMemoryCapacityMib() {
        return memoryCapacityMib;
    }

    public Long getDiskCapacityMib() {
        return diskCapacityMib;
    }

    public Double getCpuUsagePercent() {
        return cpuUsagePercent;
    }

    public Long getMemoryUsedMib() {
        return memoryUsedMib;
    }

    public Long getDiskFreeMib() {
        return diskFreeMib;
    }

    public Integer getRunningWorkloads() {
        return runningWorkloads;
    }

    public NodeStatus getStatus() {
        return status;
    }

    public long getRegistrationEpoch() {
        return registrationEpoch;
    }

    public long getLastHeartbeatSequence() {
        return lastHeartbeatSequence;
    }

    public Instant getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }

    public Instant getStatusChangedAt() {
        return statusChangedAt;
    }

    public Instant getLastInventoryAt() {
        return lastInventoryAt;
    }

    public long getLastReportSequence() {
        return lastReportSequence;
    }

    /**
     * Records the sequence of an accepted workload report.
     *
     * Reports share one increasing sequence with heartbeats,
     * so a report never repeats the sequence of an earlier one.
     */
    public void acceptWorkloadReport(
            long sequence,
            Instant receivedAt
    ) {
        Objects.requireNonNull(receivedAt, "receivedAt");

        if (sequence <= lastReportSequence) {
            throw new IllegalArgumentException(
                    "Workload report sequence must increase"
            );
        }

        this.lastReportSequence = sequence;
        this.updatedAt = receivedAt;
    }

    public boolean isReconciliationRequired() {
        return reconciliationRequired;
    }

    /**
     * Ends the reconciliation that registration or a recovery
     * from UNREACHABLE requires. Only a complete inventory
     * without untracked containers may end it.
     *
     * @return whether the node required reconciliation
     */
    public boolean completeReconciliation(Instant now) {

        Objects.requireNonNull(now, "now");

        if (!reconciliationRequired) {
            return false;
        }

        this.reconciliationRequired = false;
        this.updatedAt = now;

        return true;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getRemovedAt() {
        return removedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void acceptHeartbeat(

            long incomingEpoch,

            long incomingSequence,

            double cpuUsagePercent,

            long memoryUsedMib,

            Long diskFreeMib,

            int runningWorkloads,

            Instant receivedAt

    ) {

        // Validate everything before modifying entity state.

        validateHeartbeatIdentity(
                incomingEpoch,
                incomingSequence);

        validateHeartbeatResources(
                cpuUsagePercent,
                memoryUsedMib,
                diskFreeMib,
                runningWorkloads);

        validateHeartbeatTimestamp(receivedAt);

        // All validation has succeeded.

        this.cpuUsagePercent = cpuUsagePercent;

        this.memoryUsedMib = memoryUsedMib;

        this.diskFreeMib = diskFreeMib;

        this.runningWorkloads = runningWorkloads;

        this.lastHeartbeatSequence = incomingSequence;

        this.lastHeartbeatAt = receivedAt;

        this.updatedAt = receivedAt;
    }

    private void validateHeartbeatIdentity(

            long incomingEpoch,

            long incomingSequence

    ) {

        if (status == NodeStatus.DISABLED
                || status == NodeStatus.REMOVED) {

            throw new NodeHeartbeatException(
                    NodeHeartbeatException.Reason.NODE_NOT_ELIGIBLE);
        }

        if (incomingEpoch <= 0
                || incomingSequence <= 0) {

            throw new NodeHeartbeatException(
                    NodeHeartbeatException.Reason.INVALID_REQUEST);
        }

        if (incomingEpoch != registrationEpoch) {

            throw new NodeHeartbeatException(
                    NodeHeartbeatException.Reason.REGISTRATION_EPOCH_MISMATCH);
        }

        if (!isNewerHeartbeat(
                incomingEpoch,
                incomingSequence)) {

            throw new NodeHeartbeatException(
                    NodeHeartbeatException.Reason.STALE_HEARTBEAT);
        }
    }

    private void validateHeartbeatResources(

            double cpuUsagePercent,

            long memoryUsedMib,

            Long diskFreeMib,

            int runningWorkloads

    ) {

        if (!Double.isFinite(cpuUsagePercent)
                || cpuUsagePercent < 0.0
                || cpuUsagePercent > 100.0) {

            throw invalidResourceUsage();
        }

        if (memoryUsedMib < 0
                || memoryUsedMib > memoryCapacityMib) {

            throw invalidResourceUsage();
        }

        if (diskFreeMib != null) {

            if (diskFreeMib < 0) {

                throw invalidResourceUsage();
            }

            if (diskCapacityMib != null
                    && diskFreeMib > diskCapacityMib) {

                throw invalidResourceUsage();
            }
        }

        if (runningWorkloads < 0) {

            throw invalidResourceUsage();
        }
    }

    private NodeHeartbeatException invalidResourceUsage() {

        return new NodeHeartbeatException(
                NodeHeartbeatException.Reason.INVALID_RESOURCE_USAGE);
    }

    private void validateHeartbeatTimestamp(
            Instant receivedAt) {

        if (receivedAt == null) {

            throw invalidHeartbeatTimestamp();
        }

        if (receivedAt.isBefore(createdAt)
                || receivedAt.isBefore(updatedAt)) {

            throw invalidHeartbeatTimestamp();
        }

        if (lastHeartbeatAt != null
                && receivedAt.isBefore(lastHeartbeatAt)) {

            throw invalidHeartbeatTimestamp();
        }
    }

    private NodeHeartbeatException invalidHeartbeatTimestamp() {

        return new NodeHeartbeatException(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP);
    }

    public boolean markReady(Instant now) {

        if (status == NodeStatus.READY) {

            return false;
        }

        if (status != NodeStatus.REGISTERING
                && status != NodeStatus.SUSPECT
                && status != NodeStatus.UNREACHABLE) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.INVALID_TRANSITION);
        }

        if (lastHeartbeatAt == null) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.HEARTBEAT_REQUIRED);
        }

        validateLifecycleTimestamp(now);

        // A recovered unreachable node must reconcile
        // its workload inventory before scheduling.

        if (status == NodeStatus.UNREACHABLE) {

            reconciliationRequired = true;
        }

        applyLifecycleTransition(
                NodeStatus.READY,
                now);

        return true;
    }

    public boolean markSuspect(Instant now) {

        if (status == NodeStatus.SUSPECT) {

            return false;
        }

        if (status != NodeStatus.REGISTERING
                && status != NodeStatus.READY) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.INVALID_TRANSITION);
        }

        validateLifecycleTimestamp(now);

        applyLifecycleTransition(
                NodeStatus.SUSPECT,
                now);

        return true;
    }

    public boolean markUnreachable(Instant now) {

        if (status == NodeStatus.UNREACHABLE) {

            return false;
        }

        if (status != NodeStatus.REGISTERING
                && status != NodeStatus.READY
                && status != NodeStatus.SUSPECT) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.INVALID_TRANSITION);
        }

        validateLifecycleTimestamp(now);

        reconciliationRequired = true;

        applyLifecycleTransition(
                NodeStatus.UNREACHABLE,
                now);

        return true;
    }

    public boolean isAutomaticallyHealthManaged() {

        return switch (status) {

            case REGISTERING,
                    READY,
                    SUSPECT,
                    UNREACHABLE ->
                true;

            case DRAINING,
                    DISABLED,
                    REMOVED ->
                false;
        };
    }

    private void validateLifecycleTimestamp(
            Instant now) {

        if (now == null
                || now.isBefore(createdAt)
                || now.isBefore(updatedAt)
                || now.isBefore(statusChangedAt)
                || (lastHeartbeatAt != null
                        && now.isBefore(lastHeartbeatAt))) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.INVALID_TIMESTAMP);
        }
    }

    private void applyLifecycleTransition(
            NodeStatus targetStatus,
            Instant now) {

        this.status = targetStatus;

        this.statusChangedAt = now;

        this.updatedAt = now;
    }

}