package com.cloudforge.common.workload;

import com.cloudforge.common.enums.WorkloadState;

import java.util.Objects;

/**
 * Result of a successful workload command.
 *
 * @param state state the Agent read from Docker after the
 *              command, not the state it expected
 */
public record WorkloadCommandResult(WorkloadState state) {

    public WorkloadCommandResult {
        Objects.requireNonNull(state, "Workload state is required");
    }
}
