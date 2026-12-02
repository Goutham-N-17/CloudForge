
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.controlplane.config.HealthMonitorProperties;
import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

import org.springframework.data.domain.PageRequest;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "cloudforge.node.health-monitor", name = "enabled", havingValue = "true")
public class NodeHealthMonitor {

    private static final Logger log = LoggerFactory.getLogger(
            NodeHealthMonitor.class);

    private final NodeRepository nodeRepository;

    private final NodeHealthService nodeHealthService;

    private final NodeProperties nodeProperties;

    private final HealthMonitorProperties monitorProperties;

    private final Clock clock;

    private UUID resumeAfterId;

    public NodeHealthMonitor(
            NodeRepository nodeRepository,
            NodeHealthService nodeHealthService,
            NodeProperties nodeProperties,
            HealthMonitorProperties monitorProperties,
            Clock clock) {

        this.nodeRepository = Objects.requireNonNull(nodeRepository);

        this.nodeHealthService = Objects.requireNonNull(nodeHealthService);

        this.nodeProperties = Objects.requireNonNull(nodeProperties);

        this.monitorProperties = Objects.requireNonNull(monitorProperties);

        this.clock = Objects.requireNonNull(clock);
    }

    public record MonitoringResult(

            int batches,

            int candidates,

            int markedSuspect,

            int markedUnreachable,

            int unchanged,

            int missing,

            int failures,

            boolean batchLimitReached

    ) {
    }

    @Scheduled(scheduler = "nodeHealthTaskScheduler",

            fixedDelayString = "${cloudforge.node.health-monitor.interval-ms:5000}",

            initialDelayString = "${cloudforge.node.health-monitor.initial-delay-ms:5000}")

    public void monitorNodeHealth() {

        try {

            MonitoringResult result = runOnce();

            if (result.markedSuspect() > 0
                    || result.markedUnreachable() > 0
                    || result.failures() > 0
                    || result.batchLimitReached()) {

                log.info(
                        """
                                Node health monitoring completed: \
                                batches={}, candidates={}, \
                                suspect={}, unreachable={}, \
                                unchanged={}, missing={}, \
                                failures={}, batchLimitReached={}
                                """,
                        result.batches(),
                        result.candidates(),
                        result.markedSuspect(),
                        result.markedUnreachable(),
                        result.unchanged(),
                        result.missing(),
                        result.failures(),
                        result.batchLimitReached());

            } else {

                log.debug(
                        "Node health monitoring completed: candidates={}",
                        result.candidates());
            }

        } catch (RuntimeException exception) {

            log.error(
                    "Node health monitoring cycle failed: type={}",
                    exception.getClass().getSimpleName());
        }
    }

    public synchronized MonitoringResult runOnce() {

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        Instant suspectCutoff = now.minus(
                nodeProperties.suspectTimeout());

        Instant unreachableCutoff = now.minus(
                nodeProperties.unreachableTimeout());

        PageRequest pageRequest = PageRequest.of(
                0,
                monitorProperties.batchSize());

        UUID cursor = resumeAfterId;

        int batches = 0;
        int candidates = 0;
        int markedSuspect = 0;
        int markedUnreachable = 0;
        int unchanged = 0;
        int missing = 0;
        int failures = 0;

        boolean batchLimitReached = false;

        while (batches < monitorProperties.maxBatchesPerRun()) {

            List<UUID> candidateIds = nodeRepository.findHealthCheckCandidateIds(
                    suspectCutoff,
                    unreachableCutoff,
                    cursor,
                    pageRequest);

            if (candidateIds.isEmpty()) {

                resumeAfterId = null;

                break;
            }

            batches++;

            for (UUID nodeId : candidateIds) {

                candidates++;

                try {

                    NodeHealthService.EvaluationResult result = nodeHealthService.evaluateNode(
                            nodeId);

                    switch (result) {

                        case MARKED_SUSPECT ->
                            markedSuspect++;

                        case MARKED_UNREACHABLE ->
                            markedUnreachable++;

                        case UNCHANGED ->
                            unchanged++;

                        case NODE_NOT_FOUND ->
                            missing++;
                    }

                } catch (RuntimeException exception) {

                    failures++;

                    log.warn(
                            """
                                    Node health evaluation failed: \
                                    nodeId={}, type={}
                                    """,
                            nodeId,
                            exception.getClass()
                                    .getSimpleName());
                }
            }

            cursor = candidateIds.get(
                    candidateIds.size() - 1);

            resumeAfterId = cursor;

            if (candidateIds.size() < monitorProperties.batchSize()) {

                resumeAfterId = null;

                break;
            }

            if (batches == monitorProperties.maxBatchesPerRun()) {

                batchLimitReached = true;
            }
        }

        return new MonitoringResult(
                batches,
                candidates,
                markedSuspect,
                markedUnreachable,
                unchanged,
                missing,
                failures,
                batchLimitReached);
    }
}
