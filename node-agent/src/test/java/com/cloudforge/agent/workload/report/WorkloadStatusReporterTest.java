package com.cloudforge.agent.workload.report;

import com.cloudforge.agent.dto.AgentWorkloadInventoryRequest;
import com.cloudforge.agent.dto.AgentWorkloadInventoryResponse;
import com.cloudforge.agent.dto.AgentWorkloadStatusRequest;
import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.common.enums.WorkloadState;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkloadStatusReporterTest {

    private static final UUID NODE_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

    // Synthetic test credential only.
    private static final AgentIdentity IDENTITY = new AgentIdentity(
            AgentIdentity.CURRENT_SCHEMA_VERSION,
            URI.create("http://127.0.0.1:8080"),
            NODE_ID,
            "status-test-node",
            3,
            "A".repeat(43),
            10,
            Instant.parse("2026-12-15T10:00:00Z")
    );

    private final ScriptedRuntime runtime = new ScriptedRuntime();

    private final ScriptedClient client = new ScriptedClient();

    private final ScriptedInventoryClient inventories =
            new ScriptedInventoryClient();

    private final List<String> messages = new ArrayList<>();

    private final List<Duration> waits = new ArrayList<>();

    private long sequence;

    private long now;

    private final WorkloadStatusReporter reporter = reporter();

    /**
     * Every reporter starts with an inventory. The tests count
     * requests and sequences from the end of it.
     */
    @BeforeEach
    void sendInitialInventory() throws Exception {

        runtime.listed();

        assertTrue(reporter.reportOnce());
        assertEquals(1, inventories.requests.size());

        sequence = 0;
        inventories.requests.clear();
        runtime.nodeIds.clear();
        runtime.timeouts.clear();
        messages.clear();
    }

    // ========================================================
    // A. Regular reports
    // ========================================================

    @Test
    void shouldReportEveryListedWorkloadWithNewSequence()
            throws Exception {

        WorkloadObservation first = running(identity());
        WorkloadObservation second = exited(identity(), 137);

        runtime.listed(first, second).listed(first, second);

        assertTrue(reporter.reportOnce());
        assertTrue(reporter.reportOnce());

        assertEquals(2, client.requests.size());

        AgentWorkloadStatusRequest request = client.requests.get(0);

        assertEquals(3, request.registrationEpoch());
        assertEquals(1, request.sequence());
        assertEquals(
                List.of(
                        AgentWorkloadStatusRequest.Observation.of(first),
                        AgentWorkloadStatusRequest.Observation.of(second)
                ),
                request.observations()
        );
        assertEquals(2, client.requests.get(1).sequence());
        assertEquals(List.of(NODE_ID, NODE_ID), runtime.nodeIds);
        assertEquals(
                List.of(
                        WorkloadStatusReporter.LIST_TIMEOUT,
                        WorkloadStatusReporter.LIST_TIMEOUT
                ),
                runtime.timeouts
        );
    }

    @Test
    void shouldSendNothingForNodeWithoutWorkloads() throws Exception {

        runtime.listed();

        assertTrue(reporter.reportOnce());

        assertTrue(client.requests.isEmpty());
        assertEquals(0, sequence);
    }

    @Test
    void shouldSplitLargeListingIntoBatches() throws Exception {

        List<WorkloadObservation> observations = new ArrayList<>();

        for (int index = 0; index < 250; index++) {
            observations.add(running(identity()));
        }

        runtime.listings.add(new WorkloadListing.Listed(observations));

        assertTrue(reporter.reportOnce());

        assertEquals(
                List.of(100, 100, 50),
                client.requests.stream()
                        .map(request -> request.observations().size())
                        .toList()
        );
        assertEquals(
                List.of(1L, 2L, 3L),
                client.requests.stream()
                        .map(AgentWorkloadStatusRequest::sequence)
                        .toList()
        );
    }

    // ========================================================
    // B. Disappearing workloads
    // ========================================================

    @Test
    void shouldReportVanishedWorkloadAsAbsentOnce() throws Exception {

        WorkloadIdentity kept = identity();
        WorkloadIdentity removed = identity();

        runtime.listed(running(kept), running(removed))
                .listed(running(kept))
                .listed(running(kept));

        reporter.reportOnce();
        reporter.reportOnce();
        reporter.reportOnce();

        assertEquals(
                List.of(
                        AgentWorkloadStatusRequest.Observation.of(
                                running(kept)),
                        AgentWorkloadStatusRequest.Observation.of(
                                WorkloadObservation.absent(removed))
                ),
                client.requests.get(1).observations()
        );
        assertEquals(1, client.requests.get(2).observations().size());
    }

    /**
     * The absence must still be reported after a failed attempt.
     */
    @Test
    void shouldRepeatAbsenceAfterTemporaryFailure() throws Exception {

        WorkloadIdentity removed = identity();

        runtime.listed(running(removed)).listed().listed();
        client.answer()
                .fail(WorkloadReportFailureReason.TRANSPORT_FAILURE)
                .answer();

        assertTrue(reporter.reportOnce());
        assertFalse(reporter.reportOnce());
        assertTrue(reporter.reportOnce());

        WorkloadObservation absent =
                WorkloadObservation.absent(removed);

        assertEquals(
                List.of(AgentWorkloadStatusRequest.Observation.of(absent)),
                client.requests.get(2).observations()
        );

        // A failed report used its sequence; it is never reused.
        assertEquals(3, client.requests.get(2).sequence());
    }

    @Test
    void shouldNotCallUndeterminedWorkloadAbsent() throws Exception {

        WorkloadIdentity paused = identity();

        runtime.listed(running(paused));
        runtime.listings.add(new WorkloadListing.Listed(
                List.of(),
                List.of(paused)
        ));
        runtime.listed();

        reporter.reportOnce();
        reporter.reportOnce();
        reporter.reportOnce();

        // Nothing is sent while the container exists without a
        // reportable state, and its removal is still noticed.
        assertEquals(2, client.requests.size());
        assertEquals(
                List.of(AgentWorkloadStatusRequest.Observation.of(
                        WorkloadObservation.absent(paused))),
                client.requests.get(1).observations()
        );
    }

    /**
     * Without a complete listing nothing is known to be absent.
     */
    @Test
    void shouldNotReportWhenRuntimeCannotBeListed() throws Exception {

        WorkloadIdentity known = identity();

        runtime.listed(running(known));
        runtime.listings.add(new WorkloadListing.Unavailable(
                WorkloadListing.Problem.TIMED_OUT
        ));

        reporter.reportOnce();

        assertFalse(reporter.reportOnce());

        assertEquals(1, client.requests.size());
        assertEquals(1, sequence);
        assertTrue(messages.contains(
                "Workload listing failed; problem=TIMED_OUT"
        ));
    }

    // ========================================================
    // C. Failures
    // ========================================================

    @Test
    void shouldStopBatchesAfterTemporaryFailure() throws Exception {

        List<WorkloadObservation> observations = new ArrayList<>();

        for (int index = 0; index < 150; index++) {
            observations.add(running(identity()));
        }

        runtime.listings.add(new WorkloadListing.Listed(observations));
        client.fail(WorkloadReportFailureReason.SERVER_ERROR);

        assertFalse(reporter.reportOnce());

        assertEquals(1, client.requests.size());
        assertTrue(messages.contains(
                "Workload report failed: SERVER_ERROR; sequence=1"
        ));
    }

    @Test
    void shouldEndOnFailureThatCannotChange() {

        runtime.listed(running(identity()));
        client.fail(WorkloadReportFailureReason.AUTHENTICATION_FAILED);

        WorkloadReportException failure = assertThrows(
                WorkloadReportException.class,
                reporter::reportOnce
        );

        assertSame(
                WorkloadReportFailureReason.AUTHENTICATION_FAILED,
                failure.reason()
        );
        assertTrue(messages.contains(
                "Terminal workload report failure: AUTHENTICATION_FAILED"
        ));
    }

    @Test
    void shouldLogOnlyReportsThatChangedSomething() throws Exception {

        WorkloadObservation observation = running(identity());

        runtime.listed(observation).listed(observation);
        client.answer("RECORDED").answer("UNCHANGED");

        reporter.reportOnce();
        reporter.reportOnce();

        assertEquals(
                List.of("Workload report accepted; sequence=1"
                        + "; recorded=1; unchanged=0"
                        + "; staleGeneration=0; unknownWorkload=0"),
                messages
        );
    }

    // ========================================================
    // D. Loop
    // ========================================================

    @Test
    void shouldWaitLongerAfterEachFailure() throws Exception {

        WorkloadObservation observation = running(identity());

        runtime.listed(observation)
                .listed(observation)
                .listed(observation)
                .listed(observation)
                .listed(observation);
        client.answer()
                .fail(WorkloadReportFailureReason.RATE_LIMITED)
                .fail(WorkloadReportFailureReason.REQUEST_TIMEOUT)
                .answer();

        WorkloadStatusReporter stopping = new WorkloadStatusReporter(
                IDENTITY,
                runtime,
                identity -> ++sequence,
                client,
                inventories,
                maximum -> {
                    waits.add(maximum);
                    if (waits.size() == 5) {
                        throw new InterruptedException("stop");
                    }
                },
                messages::add
        );

        assertThrows(InterruptedException.class, stopping::run);

        // The first cycle sends the inventory.
        assertEquals(1, inventories.requests.size());
        assertEquals(
                List.of(
                        WorkloadStatusReporter.REPORT_INTERVAL,
                        WorkloadStatusReporter.REPORT_INTERVAL,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(4),
                        WorkloadStatusReporter.REPORT_INTERVAL
                ),
                waits
        );
        assertEquals("Workload status reporter started", messages.get(0));
        assertEquals(
                "Workload status reporter stopped",
                messages.get(messages.size() - 1)
        );
    }

    // ========================================================
    // E. Inventories
    // ========================================================

    @Test
    void shouldSendInventoryBeforeFirstReport() throws Exception {

        WorkloadStatusReporter starting = reporter();
        WorkloadObservation running = running(identity());
        WorkloadIdentity paused = identity();

        runtime.listings.add(new WorkloadListing.Listed(
                List.of(running),
                List.of(paused),
                2
        ));

        assertTrue(starting.reportOnce());

        assertTrue(client.requests.isEmpty());
        assertEquals(
                List.of(new AgentWorkloadInventoryRequest(
                        3,
                        1,
                        List.of(AgentWorkloadStatusRequest
                                .Observation.of(running)),
                        List.of(AgentWorkloadInventoryRequest
                                .Undetermined.of(paused)),
                        2
                )),
                inventories.requests
        );
        assertEquals(
                List.of("Workload inventory accepted; sequence=1"
                        + "; reconciliationRequired=true; matching=1"
                        + "; missing=0; mismatched=0; uncertain=1"
                        + "; unexpected=0; untracked=2"
                        + "; resolvedCommands=0"),
                messages
        );
    }

    @Test
    void shouldSendInventoryEveryFiveMinutes() throws Exception {

        runtime.listed().listed().listed();

        now = WorkloadStatusReporter.INVENTORY_INTERVAL.toNanos() - 1;
        reporter.reportOnce();
        assertTrue(inventories.requests.isEmpty());

        now++;
        reporter.reportOnce();
        assertEquals(1, inventories.requests.size());

        reporter.reportOnce();
        assertEquals(1, inventories.requests.size());
    }

    @Test
    void shouldSpaceRequestedInventories() throws Exception {

        long spacing = WorkloadStatusReporter.INVENTORY_SPACING.toNanos();

        runtime.listed().listed().listed().listed();

        reporter.requestInventory();
        now = spacing - 1;
        reporter.reportOnce();
        assertTrue(inventories.requests.isEmpty());

        now++;
        reporter.reportOnce();
        assertEquals(1, inventories.requests.size());

        // One request is answered by one inventory.
        now += spacing;
        reporter.reportOnce();
        assertEquals(1, inventories.requests.size());

        reporter.requestInventory();
        reporter.reportOnce();
        assertEquals(2, inventories.requests.size());
    }

    @Test
    void shouldRepeatInventoryAfterTemporaryFailure() throws Exception {

        WorkloadStatusReporter starting = reporter();

        runtime.listed().listed();
        inventories.fail(WorkloadReportFailureReason.SERVER_ERROR);

        assertFalse(starting.reportOnce());
        assertTrue(starting.reportOnce());

        assertTrue(client.requests.isEmpty());
        assertEquals(
                List.of(1L, 2L),
                inventories.requests.stream()
                        .map(AgentWorkloadInventoryRequest::sequence)
                        .toList()
        );
        assertTrue(messages.contains(
                "Workload inventory failed: SERVER_ERROR; sequence=1"
        ));
    }

    @Test
    void shouldRepeatRequestedInventoryAfterTemporaryFailure()
            throws Exception {

        runtime.listed().listed();
        inventories.fail(WorkloadReportFailureReason.TRANSPORT_FAILURE);

        now = WorkloadStatusReporter.INVENTORY_SPACING.toNanos();
        reporter.requestInventory();

        assertFalse(reporter.reportOnce());
        assertTrue(reporter.reportOnce());

        assertEquals(2, inventories.requests.size());
    }

    @Test
    void shouldEndOnInventoryFailureThatCannotChange() {

        WorkloadStatusReporter starting = reporter();

        runtime.listed();
        inventories.fail(WorkloadReportFailureReason.AUTHENTICATION_FAILED);

        WorkloadReportException failure = assertThrows(
                WorkloadReportException.class,
                starting::reportOnce
        );

        assertSame(
                WorkloadReportFailureReason.AUTHENTICATION_FAILED,
                failure.reason()
        );
        assertTrue(messages.contains(
                "Terminal workload inventory failure: AUTHENTICATION_FAILED"
        ));
    }

    /**
     * The node then stays unreconciled, and its workloads are
     * still reported.
     */
    @Test
    void shouldNotSendInventoryOverLimit() throws Exception {

        WorkloadStatusReporter starting = reporter();
        List<WorkloadObservation> observations = new ArrayList<>();

        for (int index = 0;
                index <= AgentWorkloadInventoryRequest.MAX_CONTAINERS;
                index++) {
            observations.add(running(identity()));
        }

        runtime.listings.add(new WorkloadListing.Listed(observations));
        runtime.listings.add(new WorkloadListing.Listed(observations));

        assertTrue(starting.reportOnce());

        assertTrue(inventories.requests.isEmpty());
        assertEquals(0, sequence);
        assertEquals(
                List.of("Workload inventory not sent"
                        + "; reason=TOO_MANY_CONTAINERS"
                        + "; containers=501"),
                messages
        );

        assertTrue(starting.reportOnce());
        assertEquals(6, client.requests.size());
    }

    /**
     * An inventory tells the Control Plane which containers are
     * gone, so the next report does not repeat it.
     */
    @Test
    void shouldContinueFromInventory() throws Exception {

        WorkloadIdentity kept = identity();
        WorkloadIdentity removed = identity();

        runtime.listed(running(kept), running(removed))
                .listed(running(kept))
                .listed(running(kept))
                .listed();

        reporter.reportOnce();

        now = WorkloadStatusReporter.INVENTORY_INTERVAL.toNanos();
        reporter.reportOnce();
        reporter.reportOnce();
        reporter.reportOnce();

        assertEquals(1, inventories.requests.size());
        assertEquals(
                List.of(AgentWorkloadStatusRequest.Observation.of(
                        running(kept))),
                client.requests.get(1).observations()
        );
        assertEquals(
                List.of(AgentWorkloadStatusRequest.Observation.of(
                        WorkloadObservation.absent(kept))),
                client.requests.get(2).observations()
        );
    }

    // ========================================================
    // Helpers
    // ========================================================

    private WorkloadStatusReporter reporter() {
        return new WorkloadStatusReporter(
                IDENTITY,
                runtime,
                identity -> ++sequence,
                client,
                inventories,
                waits::add,
                messages::add,
                () -> now
        );
    }

    private static WorkloadIdentity identity() {
        return new WorkloadIdentity(NODE_ID, UUID.randomUUID(), 1);
    }

    private static WorkloadObservation running(
            WorkloadIdentity identity
    ) {
        return new WorkloadObservation(
                identity,
                WorkloadState.RUNNING,
                "a".repeat(64),
                null
        );
    }

    private static WorkloadObservation exited(
            WorkloadIdentity identity,
            int exitCode
    ) {
        return new WorkloadObservation(
                identity,
                WorkloadState.EXITED,
                "b".repeat(64),
                exitCode
        );
    }

    /**
     * Returns prepared listings in order.
     */
    private static final class ScriptedRuntime
            implements WorkloadRuntime {

        private final Deque<WorkloadListing> listings =
                new ArrayDeque<>();

        private final List<UUID> nodeIds = new ArrayList<>();

        private final List<Duration> timeouts = new ArrayList<>();

        ScriptedRuntime listed(WorkloadObservation... observations) {
            listings.add(new WorkloadListing.Listed(
                    List.of(observations)));
            return this;
        }

        @Override
        public WorkloadListing list(UUID nodeId, Duration timeout) {
            nodeIds.add(nodeId);
            timeouts.add(timeout);
            return listings.remove();
        }

        @Override
        public WorkloadOutcome start(
                WorkloadSpec spec,
                Duration timeout
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkloadOutcome stop(
                WorkloadIdentity identity,
                Duration timeout
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkloadOutcome restart(
                WorkloadIdentity identity,
                Duration timeout
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkloadOutcome inspect(
                WorkloadIdentity identity,
                Duration timeout
        ) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Answers each request with the next prepared reply, or with
     * UNCHANGED for every workload when none is left.
     */
    private static final class ScriptedClient
            implements WorkloadStatusReporter.StatusClient {

        private record Reply(
                String outcome,
                WorkloadReportFailureReason failure
        ) {
        }

        private final Deque<Reply> replies = new ArrayDeque<>();

        private final List<AgentWorkloadStatusRequest> requests =
                new ArrayList<>();

        ScriptedClient answer() {
            return answer("UNCHANGED");
        }

        ScriptedClient answer(String outcome) {
            replies.add(new Reply(outcome, null));
            return this;
        }

        ScriptedClient fail(WorkloadReportFailureReason reason) {
            replies.add(new Reply(null, reason));
            return this;
        }

        @Override
        public AgentWorkloadStatusResponse send(
                AgentIdentity identity,
                AgentWorkloadStatusRequest request
        ) throws WorkloadReportException {

            requests.add(request);

            Reply reply = replies.isEmpty()
                    ? new Reply("UNCHANGED", null)
                    : replies.remove();

            if (reply.failure() != null) {
                throw new WorkloadReportException(reply.failure());
            }

            return new AgentWorkloadStatusResponse(
                    identity.nodeId(),
                    request.registrationEpoch(),
                    request.sequence(),
                    request.observations()
                            .stream()
                            .map(observation ->
                                    new AgentWorkloadStatusResponse
                                            .Result(
                                                    observation
                                                            .workloadId(),
                                                    reply.outcome()
                                            ))
                            .toList()
            );
        }
    }

    /**
     * Answers each inventory with counts taken from it, or fails
     * with the next prepared reason.
     */
    private static final class ScriptedInventoryClient
            implements WorkloadStatusReporter.InventoryClient {

        private final Deque<WorkloadReportFailureReason> failures =
                new ArrayDeque<>();

        private final List<AgentWorkloadInventoryRequest> requests =
                new ArrayList<>();

        ScriptedInventoryClient fail(WorkloadReportFailureReason reason) {
            failures.add(reason);
            return this;
        }

        @Override
        public AgentWorkloadInventoryResponse send(
                AgentIdentity identity,
                AgentWorkloadInventoryRequest request
        ) throws WorkloadReportException {

            requests.add(request);

            if (!failures.isEmpty()) {
                throw new WorkloadReportException(failures.remove());
            }

            return new AgentWorkloadInventoryResponse(
                    identity.nodeId(),
                    request.registrationEpoch(),
                    request.sequence(),
                    request.unidentifiedContainers() > 0,
                    request.containers().size(),
                    0,
                    0,
                    request.undetermined().size(),
                    0,
                    request.unidentifiedContainers(),
                    0
            );
        }
    }
}
