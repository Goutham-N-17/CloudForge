package com.cloudforge.agent.workload.report;

import com.cloudforge.agent.dto.AgentWorkloadInventoryRequest;
import com.cloudforge.agent.dto.AgentWorkloadInventoryResponse;
import com.cloudforge.agent.dto.AgentWorkloadStatusRequest;
import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;
import com.cloudforge.agent.heartbeat.HeartbeatRetryPolicy;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.common.enums.WorkloadState;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Reports the container states of this node, independently of
 * heartbeats and command execution.
 *
 * One thread sends all reports and inventories, so a later
 * reading always carries a higher sequence than an earlier one.
 * A failed report is not repeated: the next one reads the
 * runtime again.
 *
 * An inventory replaces the regular report when it is due: at
 * start, every five minutes, and when the Control Plane asks for
 * reconciliation, but not more than every 30 seconds.
 */
public final class WorkloadStatusReporter {

    /** Time between regular reports. */
    public static final Duration REPORT_INTERVAL =
            Duration.ofSeconds(15);

    static final Duration LIST_TIMEOUT = Duration.ofSeconds(30);

    /** Longest time between two inventories. */
    static final Duration INVENTORY_INTERVAL = Duration.ofMinutes(5);

    /** Shortest time between two requested inventories. */
    static final Duration INVENTORY_SPACING = Duration.ofSeconds(30);

    @FunctionalInterface
    public interface StatusClient {
        AgentWorkloadStatusResponse send(
                AgentIdentity identity,
                AgentWorkloadStatusRequest request
        ) throws WorkloadReportException, InterruptedException;
    }

    @FunctionalInterface
    public interface InventoryClient {
        AgentWorkloadInventoryResponse send(
                AgentIdentity identity,
                AgentWorkloadInventoryRequest request
        ) throws WorkloadReportException, InterruptedException;
    }

    @FunctionalInterface
    public interface SequenceAllocator {
        long reserveNext(AgentIdentity identity) throws IOException;
    }

    @FunctionalInterface
    public interface Waiter {
        void await(Duration maximum) throws InterruptedException;
    }

    private final AgentIdentity identity;

    private final WorkloadRuntime runtime;

    private final SequenceAllocator sequenceAllocator;

    private final StatusClient client;

    private final InventoryClient inventoryClient;

    private final Waiter waiter;

    private final Consumer<String> logger;

    private final HeartbeatRetryPolicy retryPolicy =
            new HeartbeatRetryPolicy();

    private final LongSupplier nanoTime;

    /** Workloads that the last complete report saw on the node. */
    private final Map<UUID, WorkloadIdentity> present = new HashMap<>();

    /** Set by the heartbeat thread, read by the reporting thread. */
    private volatile boolean inventoryRequested = true;

    private boolean inventoryDone;

    private long lastInventory;

    public WorkloadStatusReporter(
            AgentIdentity identity,
            WorkloadRuntime runtime,
            SequenceAllocator sequenceAllocator,
            StatusClient client,
            InventoryClient inventoryClient,
            Waiter waiter,
            Consumer<String> logger
    ) {
        this(
                identity,
                runtime,
                sequenceAllocator,
                client,
                inventoryClient,
                waiter,
                logger,
                System::nanoTime
        );
    }

    WorkloadStatusReporter(
            AgentIdentity identity,
            WorkloadRuntime runtime,
            SequenceAllocator sequenceAllocator,
            StatusClient client,
            InventoryClient inventoryClient,
            Waiter waiter,
            Consumer<String> logger,
            LongSupplier nanoTime
    ) {
        this.identity = Objects.requireNonNull(identity);
        this.runtime = Objects.requireNonNull(runtime);
        this.sequenceAllocator = Objects.requireNonNull(sequenceAllocator);
        this.client = Objects.requireNonNull(client);
        this.inventoryClient = Objects.requireNonNull(inventoryClient);
        this.waiter = Objects.requireNonNull(waiter);
        this.logger = Objects.requireNonNull(logger);
        this.nanoTime = Objects.requireNonNull(nanoTime);
    }

    /**
     * Asks for an inventory, for example because the Control
     * Plane reports that the node requires reconciliation.
     * Does not block.
     */
    public void requestInventory() {
        inventoryRequested = true;
    }

    /**
     * Reports until interrupted, or until a report is refused
     * for a reason that another attempt cannot change.
     *
     * @throws IOException if the sequence cannot be persisted
     */
    public void run() throws IOException, InterruptedException {

        int failures = 0;

        logger.accept("Workload status reporter started");

        try {
            while (true) {

                failures = reportOnce()
                        ? 0
                        : Math.min(failures + 1, Integer.MAX_VALUE - 1);

                waiter.await(failures == 0
                        ? REPORT_INTERVAL
                        : retryPolicy.delayFor(failures));
            }
        } finally {
            logger.accept("Workload status reporter stopped");
        }
    }

    /**
     * Reads the runtime and reports every workload found.
     *
     * A workload that the previous report saw and whose
     * container has disappeared since is reported as absent.
     * One whose container exists without a reportable state is
     * not reported and keeps its last observation.
     *
     * @return whether everything was acknowledged
     */
    boolean reportOnce() throws IOException, InterruptedException {

        WorkloadListing listing =
                runtime.list(identity.nodeId(), LIST_TIMEOUT);

        if (listing instanceof WorkloadListing.Unavailable unavailable) {
            logger.accept(
                    "Workload listing failed; problem="
                            + unavailable.problem()
            );
            return false;
        }

        WorkloadListing.Listed found = (WorkloadListing.Listed) listing;

        if (isInventoryDue()) {
            return sendInventory(found);
        }

        List<WorkloadObservation> observations =
                new ArrayList<>(found.observations());

        // A container without a reportable state still exists.
        Set<UUID> existing = new HashSet<>();
        observations.forEach(observation ->
                existing.add(observation.identity().workloadId()));
        found.undetermined().forEach(identity ->
                existing.add(identity.workloadId()));

        present.values()
                .stream()
                .filter(known -> !existing.contains(known.workloadId()))
                .map(WorkloadObservation::absent)
                .forEach(observations::add);

        for (int from = 0;
                from < observations.size();
                from += AgentWorkloadStatusRequest.MAX_OBSERVATIONS) {

            List<WorkloadObservation> batch = observations.subList(
                    from,
                    Math.min(
                            observations.size(),
                            from + AgentWorkloadStatusRequest
                                    .MAX_OBSERVATIONS
                    )
            );

            if (!send(batch)) {
                return false;
            }
        }

        present.clear();
        observations.stream()
                .filter(observation ->
                        observation.state() != WorkloadState.ABSENT)
                .forEach(observation -> present.put(
                        observation.identity().workloadId(),
                        observation.identity()
                ));
        found.undetermined().forEach(identity ->
                present.put(identity.workloadId(), identity));

        return true;
    }

    private boolean isInventoryDue() {

        if (!inventoryDone) {
            return true;
        }

        long since = nanoTime.getAsLong() - lastInventory;

        return since >= INVENTORY_INTERVAL.toNanos()
                || (inventoryRequested
                        && since >= INVENTORY_SPACING.toNanos());
    }

    /**
     * Sends the complete listing as an inventory.
     *
     * @return whether the inventory was acknowledged
     */
    private boolean sendInventory(WorkloadListing.Listed found)
            throws IOException, InterruptedException {

        // A request that arrives from now on asks for the next one.
        inventoryRequested = false;

        int containers = found.observations().size()
                + found.undetermined().size();

        if (containers > AgentWorkloadInventoryRequest.MAX_CONTAINERS) {

            // Not retried before the next interval; the node then
            // stays unreconciled, which keeps it safe.
            inventoryDone = true;
            lastInventory = nanoTime.getAsLong();

            logger.accept(
                    "Workload inventory not sent; reason=TOO_MANY_CONTAINERS"
                            + "; containers=" + containers
            );
            return true;
        }

        long sequence = sequenceAllocator.reserveNext(identity);

        AgentWorkloadInventoryRequest request =
                new AgentWorkloadInventoryRequest(
                        identity.registrationEpoch(),
                        sequence,
                        found.observations()
                                .stream()
                                .map(AgentWorkloadStatusRequest
                                        .Observation::of)
                                .toList(),
                        found.undetermined()
                                .stream()
                                .map(AgentWorkloadInventoryRequest
                                        .Undetermined::of)
                                .toList(),
                        found.unidentified()
                );

        AgentWorkloadInventoryResponse response;

        try {
            response = inventoryClient.send(identity, request);
        } catch (WorkloadReportException exception) {

            inventoryRequested = true;

            if (!exception.isTemporary()) {
                logger.accept(
                        "Terminal workload inventory failure: "
                                + exception.reason()
                );
                throw exception;
            }

            logger.accept(
                    "Workload inventory failed: " + exception.reason()
                            + "; sequence=" + sequence
            );
            return false;
        }

        inventoryDone = true;
        lastInventory = nanoTime.getAsLong();

        // The inventory named every container of the node.
        present.clear();
        found.observations().forEach(observation -> present.put(
                observation.identity().workloadId(),
                observation.identity()
        ));
        found.undetermined().forEach(identity ->
                present.put(identity.workloadId(), identity));

        logger.accept(
                "Workload inventory accepted"
                        + "; sequence=" + response.acceptedSequence()
                        + "; reconciliationRequired="
                        + response.reconciliationRequired()
                        + "; matching=" + response.matching()
                        + "; missing=" + response.missing()
                        + "; mismatched=" + response.mismatched()
                        + "; uncertain=" + response.uncertain()
                        + "; unexpected=" + response.unexpected()
                        + "; untracked=" + response.untracked()
                        + "; resolvedCommands="
                        + response.resolvedCommands()
        );

        return true;
    }

    private boolean send(List<WorkloadObservation> batch)
            throws IOException, InterruptedException {

        // Persisted before use, like a heartbeat sequence.
        long sequence = sequenceAllocator.reserveNext(identity);

        AgentWorkloadStatusRequest request =
                new AgentWorkloadStatusRequest(
                        identity.registrationEpoch(),
                        sequence,
                        batch.stream()
                                .map(AgentWorkloadStatusRequest
                                        .Observation::of)
                                .toList()
                );

        AgentWorkloadStatusResponse response;

        try {
            response = client.send(identity, request);
        } catch (WorkloadReportException exception) {

            if (!exception.isTemporary()) {
                logger.accept(
                        "Terminal workload report failure: "
                                + exception.reason()
                );
                throw exception;
            }

            logger.accept(
                    "Workload report failed: " + exception.reason()
                            + "; sequence=" + sequence
            );
            return false;
        }

        logOutcomes(response);

        return true;
    }

    private void logOutcomes(AgentWorkloadStatusResponse response) {

        Map<String, Integer> counts = new HashMap<>();

        response.results().forEach(result ->
                counts.merge(result.outcome(), 1, Integer::sum));

        if (counts.keySet().equals(Set.of("UNCHANGED"))) {
            return;
        }

        logger.accept(
                "Workload report accepted"
                        + "; sequence=" + response.acceptedSequence()
                        + "; recorded="
                        + counts.getOrDefault("RECORDED", 0)
                        + "; unchanged="
                        + counts.getOrDefault("UNCHANGED", 0)
                        + "; staleGeneration="
                        + counts.getOrDefault("STALE_GENERATION", 0)
                        + "; unknownWorkload="
                        + counts.getOrDefault("UNKNOWN_WORKLOAD", 0)
        );
    }
}
