package com.cloudforge.agent.workload;

import com.cloudforge.common.enums.WorkloadState;

import java.util.Objects;

/**
 * State of one workload as read from the runtime.
 *
 * @param identity observed workload
 * @param state observed container state
 * @param runtimeId runtime container ID, null when ABSENT
 * @param exitCode process exit code, present only when EXITED
 */
public record WorkloadObservation(
        WorkloadIdentity identity,
        WorkloadState state,
        String runtimeId,
        Integer exitCode
) {

    public WorkloadObservation {

        Objects.requireNonNull(
                identity,
                "Workload identity is required"
        );

        Objects.requireNonNull(
                state,
                "Workload state is required"
        );

        boolean absent = state == WorkloadState.ABSENT;

        if (absent != (runtimeId == null)) {
            throw new IllegalArgumentException(
                    "Runtime ID is required unless the workload is absent"
            );
        }

        if (runtimeId != null && runtimeId.isBlank()) {
            throw new IllegalArgumentException(
                    "Runtime ID cannot be blank"
            );
        }

        boolean exited = state == WorkloadState.EXITED;

        if (exited != (exitCode != null)) {
            throw new IllegalArgumentException(
                    "Exit code is required only for an exited workload"
            );
        }
    }

    public static WorkloadObservation absent(
            WorkloadIdentity identity
    ) {
        return new WorkloadObservation(
                identity,
                WorkloadState.ABSENT,
                null,
                null
        );
    }
}
