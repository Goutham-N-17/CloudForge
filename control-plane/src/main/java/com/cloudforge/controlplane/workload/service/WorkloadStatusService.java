package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.workload.domain.ObservationOutcome;
import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReport;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReportResponse;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.entity.WorkloadEvent;
import com.cloudforge.controlplane.workload.exception.WorkloadReportException;
import com.cloudforge.controlplane.workload.repository.WorkloadEventRepository;
import com.cloudforge.controlplane.workload.repository.WorkloadRepository;

import jakarta.validation.Validator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the container states that an Agent reports.
 *
 * The node is locked first, as in every other transaction, so
 * reports of one node are applied in sequence order. Observed
 * state is never derived from command results.
 */
@Service
public class WorkloadStatusService {

    private final NodeRepository nodes;

    private final WorkloadRepository workloads;

    private final WorkloadEventRepository events;

    private final NodeAuthenticationService authentication;

    private final Validator validator;

    private final Clock clock;

    public WorkloadStatusService(
            NodeRepository nodes,
            WorkloadRepository workloads,
            WorkloadEventRepository events,
            NodeAuthenticationService authentication,
            Validator validator,
            Clock clock
    ) {
        this.nodes = nodes;
        this.workloads = workloads;
        this.events = events;
        this.authentication = authentication;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public WorkloadStatusReportResponse report(
            UUID nodeId,
            String rawCredential,
            WorkloadStatusReport report
    ) {
        if (nodeId == null
                || report == null
                || !validator.validate(report).isEmpty()) {
            throw rejected(WorkloadReportException.Reason
                    .INVALID_REQUEST);
        }

        Node node = nodes.findByIdForUpdate(nodeId)
                .orElseThrow(() -> new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                ));

        authentication.authenticate(nodeId, rawCredential);

        if (node.getStatus() == NodeStatus.DISABLED
                || node.getStatus() == NodeStatus.REMOVED) {
            throw rejected(WorkloadReportException.Reason
                    .NODE_NOT_ELIGIBLE);
        }

        if (report.registrationEpoch()
                != node.getRegistrationEpoch()) {
            throw rejected(WorkloadReportException.Reason
                    .REGISTRATION_EPOCH_MISMATCH);
        }

        if (report.sequence() <= node.getLastReportSequence()) {
            throw rejected(WorkloadReportException.Reason
                    .STALE_REPORT);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Map<UUID, ObservationOutcome> outcomes = new HashMap<>();

        // A fixed order keeps the workload locks free of cycles.
        List<WorkloadStatusReport.Observation> ordered =
                new ArrayList<>(report.observations());
        ordered.sort(Comparator.comparing(
                WorkloadStatusReport.Observation::workloadId
        ));

        for (WorkloadStatusReport.Observation observation : ordered) {
            outcomes.put(
                    observation.workloadId(),
                    apply(node, report, observation, now)
            );
        }

        node.acceptWorkloadReport(report.sequence(), now);
        nodes.flush();

        return new WorkloadStatusReportResponse(
                node.getId(),
                node.getRegistrationEpoch(),
                report.sequence(),
                report.observations()
                        .stream()
                        .map(observation ->
                                new WorkloadStatusReportResponse.Result(
                                        observation.workloadId(),
                                        outcomes.get(
                                                observation.workloadId()
                                        )
                                ))
                        .toList()
        );
    }

    private ObservationOutcome apply(
            Node node,
            WorkloadStatusReport report,
            WorkloadStatusReport.Observation observation,
            Instant now
    ) {
        // Workloads of other nodes are not distinguished from
        // unknown ones, so a node learns nothing about them.
        Optional<Workload> found = workloads
                .findByIdForUpdate(observation.workloadId())
                .filter(workload ->
                        workload.getNodeId().equals(node.getId()));

        if (found.isEmpty()) {
            return ObservationOutcome.UNKNOWN_WORKLOAD;
        }

        Workload workload = found.get();

        if (observation.generation() != workload.getGeneration()) {
            return ObservationOutcome.STALE_GENERATION;
        }

        boolean changed = workload.observe(
                observation.state(),
                observation.runtimeId(),
                observation.exitCode(),
                report.registrationEpoch(),
                report.sequence(),
                now
        );

        if (!changed) {
            return ObservationOutcome.UNCHANGED;
        }

        events.save(new WorkloadEvent(
                workload,
                WorkloadEventSource.STATUS_REPORT
        ));

        return ObservationOutcome.RECORDED;
    }

    private static WorkloadReportException rejected(
            WorkloadReportException.Reason reason
    ) {
        return new WorkloadReportException(reason);
    }
}
