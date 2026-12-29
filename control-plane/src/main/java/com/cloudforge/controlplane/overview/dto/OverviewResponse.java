package com.cloudforge.controlplane.overview.dto;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The state of the platform at one moment, for the dashboard.
 * Removed nodes and deleted databases are not counted.
 *
 * @param commandsPerDay commands created per UTC day and type
 *                       since from; days without commands are
 *                       left out
 * @param alerts         the first alerts, errors first and then
 *                       the newest
 * @param alertsTotal    how many alerts were found
 */
public record OverviewResponse(
        Instant generatedAt,
        LocalDate from,
        NodeCounts nodes,
        DeploymentCounts deployments,
        long projects,
        DatabaseCounts managedDatabases,
        List<NodeCapacity> capacity,
        List<DailyCommands> commandsPerDay,
        List<Alert> alerts,
        int alertsTotal
) {

    public OverviewResponse {
        capacity = List.copyOf(capacity);
        commandsPerDay = List.copyOf(commandsPerDay);
        alerts = List.copyOf(alerts);
    }

    public record NodeCounts(
            long total,
            long ready,
            long suspect,
            long unreachable,
            long other
    ) {
    }

    /**
     * @param running    should run and were last reported running
     * @param notRunning should run but were not reported running
     * @param stopped    stopped on request
     */
    public record DeploymentCounts(
            long total,
            long running,
            long notRunning,
            long stopped
    ) {
    }

    public record DatabaseCounts(
            long total,
            long ready,
            long failed
    ) {
    }

    /**
     * Capacity of a node and what active reservations hold.
     */
    public record NodeCapacity(
            UUID nodeId,
            String nodeName,
            NodeStatus status,
            int cpuCapacityMillicores,
            long cpuReservedMillicores,
            long memoryCapacityMib,
            long memoryReservedMib
    ) {
    }

    public record DailyCommands(
            LocalDate day,
            CommandType type,
            long count
    ) {
    }

    public enum Severity {
        ERROR,
        WARNING
    }

    public enum AlertKind {
        /** The node missed its heartbeats past the unreachable timeout. */
        NODE_UNREACHABLE,
        /** The node missed its heartbeats past the suspect timeout. */
        NODE_SUSPECT,
        /** The node is ready but its inventory was not reconciled. */
        NODE_RECONCILIATION_REQUIRED,
        /**
         * Should run and is not reported running; no command is
         * active, and no start or restart succeeded within the last
         * two minutes without a report since.
         */
        WORKLOAD_NOT_RUNNING,
        /** A command failed or expired in the last 24 hours. */
        COMMAND_FAILED,
        /** Provisioning of a managed database failed. */
        DATABASE_FAILED
    }

    /**
     * @param subjectId the node, deployment, command or database
     * @param subject   its name: a node name or project/name
     */
    public record Alert(
            Severity severity,
            AlertKind kind,
            UUID subjectId,
            String subject,
            Instant since
    ) {
    }
}
