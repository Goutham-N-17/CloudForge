package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.node.entity.Node;

import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Applies a successful command result to its workload.
 */
@Component
public class WorkloadCommandCompletion {

    private final ResourceReservationService reservations;

    public WorkloadCommandCompletion(
            ResourceReservationService reservations
    ) {
        this.reservations = reservations;
    }

    /**
     * Releases the resources of a stopped workload.
     *
     * Called in the result transaction, after the lease of the
     * attempt and the observed state were checked. A failed or
     * expired command releases nothing, because the container
     * may be running.
     */
    public void onSucceeded(
            Node node,
            Command command,
            Instant now
    ) {
        if (command.getCommandType() == CommandType.WORKLOAD_STOP) {
            reservations.release(
                    node,
                    command.getWorkloadId(),
                    now
            );
        }
    }
}
