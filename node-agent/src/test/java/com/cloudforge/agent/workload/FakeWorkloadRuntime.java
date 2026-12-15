package com.cloudforge.agent.workload;

import com.cloudforge.common.enums.WorkloadState;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * In-memory WorkloadRuntime for tests that must not need a
 * container engine.
 *
 * Two kinds of fault can be armed for the next operation:
 *
 * - failNext: the operation is refused and changes nothing.
 * - loseNextResponse: the operation takes effect, but the
 *   caller only learns that its outcome is uncertain.
 */
final class FakeWorkloadRuntime implements WorkloadRuntime {

    private record Container(
            WorkloadSpec spec,
            String runtimeId,
            WorkloadState state
    ) {

        Container withState(WorkloadState newState) {
            return new Container(spec, runtimeId, newState);
        }
    }

    private final Map<UUID, Container> containers =
            new HashMap<>();

    private int createdContainers;

    private WorkloadFailureReason nextFailure;

    private WorkloadUncertaintyReason nextLostResponse;

    // ========================================================
    // A. Test controls
    // ========================================================

    synchronized void failNext(WorkloadFailureReason reason) {
        nextFailure = Objects.requireNonNull(reason);
    }

    synchronized void loseNextResponse(
            WorkloadUncertaintyReason reason
    ) {
        nextLostResponse = Objects.requireNonNull(reason);
    }

    synchronized int createdContainers() {
        return createdContainers;
    }

    // ========================================================
    // B. Runtime operations
    // ========================================================

    @Override
    public WorkloadOutcome start(
            WorkloadSpec spec,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(spec, "Workload spec is required");

        return execute(spec.identity(), timeout, () -> {

            Container existing = find(spec.identity());

            if (existing == null) {
                createdContainers++;
                existing = new Container(
                        spec,
                        "fake-" + UUID.randomUUID(),
                        WorkloadState.CREATED
                );
            } else if (!existing.spec().equals(spec)) {
                return failed(
                        WorkloadFailureReason.WORKLOAD_CONFLICT
                );
            }

            return save(existing.withState(WorkloadState.RUNNING));
        });
    }

    @Override
    public WorkloadOutcome stop(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        return execute(identity, timeout, () -> {

            Container existing = find(identity);

            if (existing == null) {
                return absent(identity);
            }

            return save(
                    existing.state() == WorkloadState.RUNNING
                            ? existing.withState(
                                    WorkloadState.EXITED
                            )
                            : existing
            );
        });
    }

    @Override
    public WorkloadOutcome restart(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        return execute(identity, timeout, () -> {

            Container existing = find(identity);

            return existing == null
                    ? failed(WorkloadFailureReason.WORKLOAD_ABSENT)
                    : save(existing.withState(
                            WorkloadState.RUNNING
                    ));
        });
    }

    @Override
    public WorkloadOutcome inspect(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        return execute(identity, timeout, () -> {

            Container existing = find(identity);

            return existing == null
                    ? absent(identity)
                    : succeeded(existing);
        });
    }

    @Override
    public synchronized WorkloadListing list(
            UUID nodeId,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(nodeId, "Node ID is required");

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Operation timeout must be positive"
            );
        }

        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "Workload operation interrupted"
            );
        }

        if (nextFailure != null) {
            nextFailure = null;
            return new WorkloadListing.Unavailable(
                    WorkloadListing.Problem.RUNTIME_UNAVAILABLE
            );
        }

        return new WorkloadListing.Listed(containers.values()
                .stream()
                .filter(container -> container.spec()
                        .identity()
                        .nodeId()
                        .equals(nodeId))
                .map(container -> succeeded(container))
                .map(outcome -> ((WorkloadOutcome.Succeeded) outcome)
                        .observation())
                .toList());
    }

    // ========================================================
    // C. Shared rules
    // ========================================================

    private synchronized WorkloadOutcome execute(
            WorkloadIdentity identity,
            Duration timeout,
            Supplier<WorkloadOutcome> operation
    ) throws InterruptedException {

        Objects.requireNonNull(
                identity,
                "Workload identity is required"
        );

        Objects.requireNonNull(
                timeout,
                "Operation timeout is required"
        );

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Operation timeout must be positive"
            );
        }

        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException(
                    "Workload operation interrupted"
            );
        }

        if (nextFailure != null) {
            WorkloadFailureReason reason = nextFailure;
            nextFailure = null;
            return failed(reason);
        }

        Container existing = find(identity);

        boolean foreign = existing != null
                && !existing.spec().identity().equals(identity);

        WorkloadOutcome outcome = foreign
                ? failed(WorkloadFailureReason.WORKLOAD_CONFLICT)
                : operation.get();

        if (nextLostResponse != null) {
            WorkloadUncertaintyReason reason = nextLostResponse;
            nextLostResponse = null;
            return new WorkloadOutcome.Uncertain(reason);
        }

        return outcome;
    }

    private Container find(WorkloadIdentity identity) {
        return containers.get(identity.workloadId());
    }

    private WorkloadOutcome save(Container container) {

        containers.put(
                container.spec().identity().workloadId(),
                container
        );

        return succeeded(container);
    }

    private static WorkloadOutcome succeeded(
            Container container
    ) {
        return new WorkloadOutcome.Succeeded(
                new WorkloadObservation(
                        container.spec().identity(),
                        container.state(),
                        container.runtimeId(),
                        container.state() == WorkloadState.EXITED
                                ? 0
                                : null
                )
        );
    }

    private static WorkloadOutcome absent(
            WorkloadIdentity identity
    ) {
        return new WorkloadOutcome.Succeeded(
                WorkloadObservation.absent(identity)
        );
    }

    private static WorkloadOutcome failed(
            WorkloadFailureReason reason
    ) {
        return new WorkloadOutcome.Failed(reason);
    }
}
