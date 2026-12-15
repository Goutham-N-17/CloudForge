package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.workload.exception.WorkloadReportException;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Checks shared by workload status reports and inventories.
 *
 * Both share the report sequence of the node, so a status
 * report and an inventory never accept the same sequence.
 */
@Component
public class ReportingNodeGuard {

    private final NodeRepository nodes;

    private final NodeAuthenticationService authentication;

    public ReportingNodeGuard(
            NodeRepository nodes,
            NodeAuthenticationService authentication
    ) {
        this.nodes = nodes;
        this.authentication = authentication;
    }

    /**
     * Locks the node and checks credential, status, epoch and
     * sequence, in this order. Must run in the caller's
     * transaction, so that the lock is kept.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Node lock(
            UUID nodeId,
            String rawCredential,
            long registrationEpoch,
            long sequence
    ) {
        Node node = nodes.findByIdForUpdate(nodeId)
                .orElseThrow(() -> new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                ));

        authentication.authenticate(nodeId, rawCredential);

        if (node.getStatus() == NodeStatus.DISABLED
                || node.getStatus() == NodeStatus.REMOVED) {
            throw new WorkloadReportException(
                    WorkloadReportException.Reason.NODE_NOT_ELIGIBLE
            );
        }

        if (registrationEpoch != node.getRegistrationEpoch()) {
            throw new WorkloadReportException(
                    WorkloadReportException.Reason
                            .REGISTRATION_EPOCH_MISMATCH
            );
        }

        if (sequence <= node.getLastReportSequence()) {
            throw new WorkloadReportException(
                    WorkloadReportException.Reason.STALE_REPORT
            );
        }

        return node;
    }
}
