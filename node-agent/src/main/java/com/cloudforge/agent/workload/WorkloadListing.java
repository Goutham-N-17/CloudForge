package com.cloudforge.agent.workload;

import java.util.List;
import java.util.Objects;

/**
 * Result of listing the workloads of a node.
 */
public sealed interface WorkloadListing {

    /**
     * Every workload container of the node, in two groups.
     *
     * @param observations workloads whose state could be read
     * @param undetermined workloads whose container exists but
     *                     has no state to report: one in a
     *                     passing state such as paused or being
     *                     removed, or several containers for one
     *                     workload. They are not absent.
     */
    record Listed(
            List<WorkloadObservation> observations,
            List<WorkloadIdentity> undetermined
    ) implements WorkloadListing {

        public Listed {
            observations = List.copyOf(observations);
            undetermined = List.copyOf(undetermined);
        }

        public Listed(List<WorkloadObservation> observations) {
            this(observations, List.of());
        }
    }

    /**
     * The runtime could not be read completely.
     */
    record Unavailable(Problem problem) implements WorkloadListing {

        public Unavailable {
            Objects.requireNonNull(problem, "Problem is required");
        }
    }

    enum Problem {

        RUNTIME_UNAVAILABLE,

        TIMED_OUT,

        UNVERIFIABLE_RESPONSE
    }
}
