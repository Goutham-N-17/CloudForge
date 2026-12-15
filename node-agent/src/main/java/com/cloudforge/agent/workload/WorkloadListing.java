package com.cloudforge.agent.workload;

import java.util.List;
import java.util.Objects;

/**
 * Result of listing the workloads of a node.
 */
public sealed interface WorkloadListing {

    /**
     * Every container with the labels of the node.
     *
     * @param observations workloads whose state could be read
     * @param undetermined workloads whose container exists but
     *                     has no state to report: one in a
     *                     passing state such as paused or being
     *                     removed, or several containers for one
     *                     workload. They are not absent.
     * @param unidentified containers with the labels of the node
     *                     but without a valid workload identity
     */
    record Listed(
            List<WorkloadObservation> observations,
            List<WorkloadIdentity> undetermined,
            int unidentified
    ) implements WorkloadListing {

        public Listed {
            observations = List.copyOf(observations);
            undetermined = List.copyOf(undetermined);

            if (unidentified < 0) {
                throw new IllegalArgumentException(
                        "Unidentified containers cannot be negative"
                );
            }
        }

        public Listed(
                List<WorkloadObservation> observations,
                List<WorkloadIdentity> undetermined
        ) {
            this(observations, undetermined, 0);
        }

        public Listed(List<WorkloadObservation> observations) {
            this(observations, List.of(), 0);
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
