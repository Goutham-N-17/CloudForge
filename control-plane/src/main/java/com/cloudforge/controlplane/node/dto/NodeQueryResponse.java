
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.entity.Node;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NodeQueryResponse(

        UUID nodeId,

        String nodeName,

        String hostname,

        String platform,

        String architecture,

        String osVersion,

        String agentVersion,

        int cpuCapacityMillicores,

        long memoryCapacityMib,

        Long diskCapacityMib,

        Double cpuUsagePercent,

        Long memoryUsedMib,

        Long diskFreeMib,

        Integer runningWorkloads,

        NodeStatus status,

        long registrationEpoch,

        long lastHeartbeatSequence,

        Instant lastHeartbeatAt,

        Instant statusChangedAt,

        Instant lastInventoryAt,

        boolean reconciliationRequired,

        boolean schedulable,

        Instant createdAt,

        Instant updatedAt,

        Instant removedAt

) {

    public NodeQueryResponse {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                nodeName,
                "Node name is required"
        );

        Objects.requireNonNull(
                status,
                "Node status is required"
        );

        Objects.requireNonNull(
                statusChangedAt,
                "Status change timestamp is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        Objects.requireNonNull(
                updatedAt,
                "Update timestamp is required"
        );

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (lastHeartbeatSequence < 0) {

            throw new IllegalArgumentException(
                    "Heartbeat sequence must not be negative"
            );
        }

        boolean expectedSchedulable =
                status == NodeStatus.READY
                        && !reconciliationRequired;

        if (schedulable != expectedSchedulable) {

            throw new IllegalArgumentException(
                    "Inconsistent scheduling eligibility"
            );
        }
    }


    public static NodeQueryResponse from(Node node) {

        Objects.requireNonNull(
                node,
                "Node is required"
        );

        return new NodeQueryResponse(

                node.getId(),

                node.getNodeName(),

                node.getHostname(),

                node.getPlatform(),

                node.getArchitecture(),

                node.getOsVersion(),

                node.getAgentVersion(),

                node.getCpuCapacityMillicores(),

                node.getMemoryCapacityMib(),

                node.getDiskCapacityMib(),

                node.getCpuUsagePercent(),

                node.getMemoryUsedMib(),

                node.getDiskFreeMib(),

                node.getRunningWorkloads(),

                node.getStatus(),

                node.getRegistrationEpoch(),

                node.getLastHeartbeatSequence(),

                node.getLastHeartbeatAt(),

                node.getStatusChangedAt(),

                node.getLastInventoryAt(),

                node.isReconciliationRequired(),

                node.getStatus() == NodeStatus.READY
                        && !node.isReconciliationRequired(),

                node.getCreatedAt(),

                node.getUpdatedAt(),

                node.getRemovedAt()
        );
    }
}
