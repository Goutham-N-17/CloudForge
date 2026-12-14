package com.cloudforge.agent.workload;

import java.util.Objects;

/**
 * Result of one runtime operation.
 *
 * The hierarchy is sealed, so a switch over an outcome must
 * handle every case and an uncertain outcome cannot be
 * overlooked or treated as a failure by accident.
 */
public sealed interface WorkloadOutcome {

    /**
     * The operation took effect, or was already satisfied.
     */
    record Succeeded(
            WorkloadObservation observation
    ) implements WorkloadOutcome {

        public Succeeded {
            Objects.requireNonNull(
                    observation,
                    "Workload observation is required"
            );
        }
    }

    /**
     * The operation definitively did not succeed.
     */
    record Failed(
            WorkloadFailureReason reason
    ) implements WorkloadOutcome {

        public Failed {
            Objects.requireNonNull(
                    reason,
                    "Workload failure reason is required"
            );
        }
    }

    /**
     * The operation may or may not have taken effect.
     *
     * The workload must be inspected before the operation is
     * repeated. This must not be reported as a failure.
     */
    record Uncertain(
            WorkloadUncertaintyReason reason
    ) implements WorkloadOutcome {

        public Uncertain {
            Objects.requireNonNull(
                    reason,
                    "Workload uncertainty reason is required"
            );
        }
    }
}
