
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.entity.Node;

import com.cloudforge.controlplane.node.exception.NodeLifecycleException;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

import java.util.Objects;

@Component
public final class NodeHealthPolicy {

    private final NodeProperties nodeProperties;

    public NodeHealthPolicy(
            NodeProperties nodeProperties) {

        this.nodeProperties = Objects.requireNonNull(
                nodeProperties);
    }

    public NodeStatus evaluateTimeout(
            Node node,
            Instant now) {

        Objects.requireNonNull(node);

        validateEvaluationTimestamp(
                node,
                now);

        NodeStatus currentStatus = node.getStatus();

        if (!node.isAutomaticallyHealthManaged()) {

            return currentStatus;
        }

        if (currentStatus == NodeStatus.UNREACHABLE) {

            return currentStatus;
        }

        Duration age = heartbeatAge(
                node,
                now);

        if (age.compareTo(
                nodeProperties.unreachableTimeout()) >= 0) {

            return NodeStatus.UNREACHABLE;
        }

        if (age.compareTo(
                nodeProperties.suspectTimeout()) >= 0) {

            return NodeStatus.SUSPECT;
        }

        return currentStatus;
    }

    public boolean requiresUnreachableTransition(
            Node node,
            Instant now) {

        Objects.requireNonNull(node);

        return node.isAutomaticallyHealthManaged()
                && node.getStatus() != NodeStatus.UNREACHABLE
                && evaluateTimeout(node, now) == NodeStatus.UNREACHABLE;
    }

    public Duration heartbeatAge(
            Node node,
            Instant now) {

        Objects.requireNonNull(node);

        validateEvaluationTimestamp(
                node,
                now);

        Instant referenceTime = node.getLastHeartbeatAt() != null
                ? node.getLastHeartbeatAt()
                : node.getCreatedAt();

        return Duration.between(
                referenceTime,
                now);
    }

    private void validateEvaluationTimestamp(
            Node node,
            Instant now) {

        if (now == null
                || now.isBefore(node.getCreatedAt())
                || now.isBefore(node.getUpdatedAt())
                || now.isBefore(node.getStatusChangedAt())
                || (node.getLastHeartbeatAt() != null
                        && now.isBefore(
                                node.getLastHeartbeatAt()))) {

            throw new NodeLifecycleException(
                    NodeLifecycleException.Reason.INVALID_TIMESTAMP);
        }
    }

    public boolean isSchedulingEligible(
            Node node,
            Instant now) {

        Objects.requireNonNull(node);

        if (!node.isSchedulable()) {

            return false;
        }

        if (node.getLastHeartbeatAt() == null) {

            return false;
        }

        try {

            return evaluateTimeout(node, now) == NodeStatus.READY;

        } catch (NodeLifecycleException exception) {

            if (exception.getReason() == NodeLifecycleException.Reason.INVALID_TIMESTAMP) {

                return false;
            }

            throw exception;
        }
    }

}
