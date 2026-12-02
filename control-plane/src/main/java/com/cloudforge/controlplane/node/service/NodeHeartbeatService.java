
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;
import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeHeartbeatResponse;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;

import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.EntityNotFoundException;

import jakarta.validation.Validator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class NodeHeartbeatService {

        private final NodeRepository nodeRepository;

        private final NodeMetricRepository nodeMetricRepository;

        private final NodeAuthenticationService authenticationService;

        private final MetricSamplingPolicy metricSamplingPolicy;

        private final NodeProperties nodeProperties;

        private final Validator validator;

        private final Clock clock;

        private final NodeHealthPolicy nodeHealthPolicy;

        @PersistenceContext
        private EntityManager entityManager;

        public NodeHeartbeatService(
                        NodeRepository nodeRepository,
                        NodeMetricRepository nodeMetricRepository,
                        NodeAuthenticationService authenticationService,
                        MetricSamplingPolicy metricSamplingPolicy,
                        NodeProperties nodeProperties,
                        Validator validator,
                        Clock clock) {

                this.nodeRepository = Objects.requireNonNull(nodeRepository);

                this.nodeMetricRepository = Objects.requireNonNull(nodeMetricRepository);

                this.authenticationService = Objects.requireNonNull(authenticationService);

                this.metricSamplingPolicy = Objects.requireNonNull(metricSamplingPolicy);

                this.nodeProperties = Objects.requireNonNull(nodeProperties);

                this.validator = Objects.requireNonNull(validator);

                this.clock = Objects.requireNonNull(clock);

                this.nodeHealthPolicy = new NodeHealthPolicy(nodeProperties);
        }

        @Transactional
        public NodeHeartbeatResponse acceptHeartbeat(
                        UUID nodeId,
                        String rawCredential,
                        NodeHeartbeatRequest request) {

                validateRequest(nodeId, request);

                // Acquire the node lock before authentication
                // to preserve the established lock ordering.

                Node node = lockNode(nodeId);

                authenticationService.authenticate(
                                nodeId,
                                rawCredential);

                // Obtain server time after acquiring locks
                // and completing authentication.

                Instant receivedAt = clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);

                boolean unreachableTimeoutExceeded = evaluateUnreachableTimeout(
                                node,
                                receivedAt);

                node.acceptHeartbeat(
                                request.registrationEpoch(),
                                request.sequence(),
                                request.cpuUsagePercent(),
                                request.memoryUsedMib(),
                                request.diskFreeMib(),
                                request.runningWorkloads(),
                                receivedAt);

                applyHeartbeatLifecycle(
                                node,
                                receivedAt,
                                unreachableTimeoutExceeded);

                sampleMetricsIfDue(node, receivedAt);

                // Hibernate dirty checking persists the node.
                // Explicit save(node) is unnecessary.

                entityManager.flush();

                return new NodeHeartbeatResponse(
                                node.getId(),
                                node.getRegistrationEpoch(),
                                node.getLastHeartbeatSequence(),
                                node.getStatus(),
                                node.isReconciliationRequired(),
                                nodeProperties.heartbeatIntervalSeconds(),
                                receivedAt);
        }

        private void validateRequest(
                        UUID nodeId,
                        NodeHeartbeatRequest request) {

                if (nodeId == null || request == null) {

                        throw new NodeHeartbeatException(
                                        NodeHeartbeatException.Reason.INVALID_REQUEST);
                }

                if (!validator.validate(request).isEmpty()) {

                        throw new NodeHeartbeatException(
                                        NodeHeartbeatException.Reason.INVALID_REQUEST);
                }
        }

        private Node lockNode(UUID nodeId) {

                Node node = nodeRepository.findById(nodeId)
                                .orElseThrow(this::authenticationFailed);

                try {

                        entityManager.refresh(
                                        node,
                                        LockModeType.PESSIMISTIC_WRITE);

                } catch (EntityNotFoundException exception) {

                        throw authenticationFailed();
                }

                return node;
        }

        private AuthenticationException authenticationFailed() {

                return new AuthenticationException(
                                AuthenticationException.Reason.INVALID_CREDENTIAL);
        }

        private void sampleMetricsIfDue(
                        Node node,
                        Instant receivedAt) {

                Optional<NodeMetric> latestMetric = nodeMetricRepository
                                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                                                node.getId());

                boolean samplingRequired = metricSamplingPolicy.shouldSample(
                                node.getRegistrationEpoch(),
                                receivedAt,
                                latestMetric);

                if (!samplingRequired) {
                        return;
                }

                NodeMetric metric = new NodeMetric(
                                node,
                                node.getRegistrationEpoch(),
                                node.getLastHeartbeatSequence(),
                                node.getCpuUsagePercent(),
                                node.getMemoryUsedMib(),
                                node.getMemoryCapacityMib(),
                                node.getDiskFreeMib(),
                                node.getDiskCapacityMib(),
                                node.getRunningWorkloads(),
                                node.getCpuCapacityMillicores(),
                                receivedAt,
                                receivedAt);

                nodeMetricRepository.save(metric);
        }

        private void applyHeartbeatLifecycle(
                        Node node,
                        Instant receivedAt,
                        boolean unreachableTimeoutExceeded) {

                if (!node.isAutomaticallyHealthManaged()) {

                        return;
                }

                if (unreachableTimeoutExceeded) {

                        node.markUnreachable(receivedAt);
                }

                switch (node.getStatus()) {

                        case REGISTERING,
                                        SUSPECT,
                                        UNREACHABLE ->
                                node.markReady(
                                                receivedAt);

                        case READY,
                                        DRAINING,
                                        DISABLED,
                                        REMOVED -> {
                                // No automatic transition required.
                        }
                }
        }

        private boolean evaluateUnreachableTimeout(
                        Node node,
                        Instant receivedAt) {

                try {

                        return nodeHealthPolicy
                                        .requiresUnreachableTransition(
                                                        node,
                                                        receivedAt);

                } catch (NodeLifecycleException exception) {

                        if (exception.getReason() == NodeLifecycleException.Reason.INVALID_TIMESTAMP) {

                                throw new NodeHeartbeatException(
                                                NodeHeartbeatException.Reason.INVALID_TIMESTAMP);
                        }

                        throw exception;
                }
        }

}
