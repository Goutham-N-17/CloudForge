package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.agent.workload.WorkloadUncertaintyReason;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Container lifecycle rules, verified against scripted Docker
 * responses. Real Docker behavior is covered separately.
 */
class DockerWorkloadRuntimeTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    1
            );

    private static final WorkloadSpec SPEC = new WorkloadSpec(
            IDENTITY,
            new ImageReference("nginx:alpine"),
            new ResourceLimits(250, 64),
            List.of(new PortMapping(18080, 80))
    );

    private static final String FIRST_START =
            "2026-07-17T10:00:00Z";

    private static final String SECOND_START =
            "2026-07-17T10:05:00Z";

    private static final String REQUESTED_PORTS = """
            {"80/tcp":[{"HostIp":"127.0.0.1","HostPort":"18080"}]}""";

    private static final String INSPECT = "container inspect";

    private static final String CREATE = "container create";

    private static final String START = "container start";

    private static final String STOP = "container stop";

    private static final String RESTART = "container restart";

    private static final String CONNECT = "network connect";

    private static final String IMAGE_INSPECT = "image inspect";

    private static final String PULL = "image pull";

    private static final String LIST = "container ls";

    private static final String FIRST_ID = "1".repeat(64);

    private static final String SECOND_ID = "2".repeat(64);

    private final ScriptedDocker docker = new ScriptedDocker();

    private final List<String> messages = new ArrayList<>();

    private final DockerWorkloadRuntime runtime =
            new DockerWorkloadRuntime(docker, messages::add);

    // ========================================================
    // A. Start
    // ========================================================

    @Test
    void shouldPullCreateAndStartMissingWorkload()
            throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, error("No such image: nginx"))
                .on(PULL, success())
                .on(CREATE, success())
                .on(INSPECT, container("created", FIRST_START))
                .on(START, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();

        assertEquals(
                List.of("image", "pull", "--quiet", "nginx:alpine"),
                docker.calls.get(2)
        );
        assertEquals(
                DockerContainerDefinition.createArguments(SPEC),
                docker.calls.get(3)
        );
    }

    @Test
    void shouldNotPullImageThatIsAlreadyPresent()
            throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, success())
                .on(INSPECT, container("created", FIRST_START))
                .on(START, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldContinueWithContainerCreatedConcurrently()
            throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, nameConflict())
                .on(INSPECT, container("running", FIRST_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldWaitForContainerThatIsNotVisibleYet()
            throws Exception {

        // The name is reserved before its container is visible.
        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, nameConflict())
                .on(INSPECT, absent())
                .on(CREATE, nameConflict())
                .on(INSPECT, container("running", FIRST_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldCreateAfterOtherCreationWasAbandoned()
            throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, nameConflict())
                .on(INSPECT, absent())
                .on(CREATE, success())
                .on(INSPECT, container("created", FIRST_START))
                .on(START, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldStopWaitingForOtherCreationAtTimeLimit()
            throws Exception {

        DockerCommandRunner neverVisible =
                (arguments, timeout) -> switch (arguments.get(1)) {
                    case "create" -> nameConflict();
                    default -> arguments.get(0).equals("image")
                            ? success()
                            : absent();
                };

        assertEquals(
                uncertain(WorkloadUncertaintyReason.TIMED_OUT),
                new DockerWorkloadRuntime(
                        neverVisible,
                        messages::add
                ).start(SPEC, Duration.ofMillis(350))
        );
    }

    @Test
    void shouldReportUnavailableImageWithoutCreating()
            throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, error("No such image: nginx"))
                .on(PULL, error("manifest unknown"));

        assertEquals(
                failed(WorkloadFailureReason.IMAGE_UNAVAILABLE),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldReportRejectedCreation() throws Exception {

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, error("range of CPUs is from 0.01"))
                .on(INSPECT, absent());

        assertEquals(
                failed(WorkloadFailureReason.RUNTIME_ERROR),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Bind for 127.0.0.1:18080 failed:"
                    + " port is already allocated",
            "failed to bind host port: address already in use",
            "Ports are not available: exposing port TCP"
    })
    void shouldReportUnavailablePort(String message)
            throws Exception {

        docker.on(INSPECT, container("created", FIRST_START))
                .on(START, error(message))
                .on(INSPECT, container("created", FIRST_START));

        assertEquals(
                failed(WorkloadFailureReason.PORT_UNAVAILABLE),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    /**
     * Docker 29.4 detaches the container when its first start
     * fails, and reports every later start as successful.
     */
    @Test
    void shouldReconnectNetworkLostByEarlierPortConflict()
            throws Exception {

        docker.on(INSPECT, detached("created", FIRST_START))
                .on(CONNECT, success())
                .on(START, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        assertEquals(
                List.of(
                        "network", "connect", "bridge",
                        "cloudforge-" + IDENTITY.workloadId()
                ),
                docker.calls.get(1)
        );

        docker.on(INSPECT, detached("running", FIRST_START))
                .on(CONNECT, success())
                .on(RESTART, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.restart(IDENTITY, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldNotAcceptRunningContainerWithoutItsPorts()
            throws Exception {

        // The repair fails, but Docker still starts the process.
        docker.on(INSPECT, detached("created", FIRST_START))
                .on(CONNECT, error("network bridge not found"))
                .on(START, success())
                .on(INSPECT, detached("running", SECOND_START));

        assertEquals(
                failed(WorkloadFailureReason.RUNTIME_ERROR),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.on(INSPECT, detached("running", SECOND_START));

        assertEquals(
                failed(WorkloadFailureReason.RUNTIME_ERROR),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.on(INSPECT, detached("created", FIRST_START))
                .on(CONNECT, DockerCommandResult.timeout());

        assertEquals(
                uncertain(WorkloadUncertaintyReason.TIMED_OUT),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldReportWorkloadThatDoesNotStayRunning()
            throws Exception {

        // Docker reports success because the process started.
        docker.on(INSPECT, container("created", FIRST_START))
                .on(START, success())
                .on(INSPECT, container("exited", SECOND_START));

        assertEquals(
                failed(WorkloadFailureReason.START_FAILED),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    // ========================================================
    // B. Stop and restart
    // ========================================================

    @Test
    void shouldReportContainerThatRefusesToStop()
            throws Exception {

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, error("permission denied"))
                .on(INSPECT, container("running", FIRST_START));

        assertEquals(
                failed(WorkloadFailureReason.RUNTIME_ERROR),
                runtime.stop(IDENTITY, TIMEOUT)
        );

        docker.assertFinished();
    }

    @ParameterizedTest
    @CsvSource({"60, 10", "8, 2", "2, 1"})
    void shouldFitStopGraceIntoTimeBudget(
            long timeoutSeconds,
            String expectedGrace
    ) throws Exception {

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, success())
                .on(INSPECT, container("exited", FIRST_START));

        assertEquals(
                succeeded(WorkloadState.EXITED),
                runtime.stop(
                        IDENTITY,
                        Duration.ofSeconds(timeoutSeconds)
                )
        );

        assertEquals(
                List.of(
                        "container", "stop",
                        "-t", expectedGrace,
                        "cloudforge-" + IDENTITY.workloadId()
                ),
                docker.calls.get(1)
        );
    }

    @Test
    void shouldAcceptRestartOnlyWithNewStartTime()
            throws Exception {

        docker.on(INSPECT, container("running", FIRST_START))
                .on(RESTART, success())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.restart(IDENTITY, TIMEOUT)
        );

        docker.on(INSPECT, container("running", FIRST_START))
                .on(RESTART, error("cannot stop container"))
                .on(INSPECT, container("running", FIRST_START));

        assertEquals(
                failed(WorkloadFailureReason.RUNTIME_ERROR),
                runtime.restart(IDENTITY, TIMEOUT)
        );

        docker.assertFinished();
    }

    // ========================================================
    // C. Ownership
    // ========================================================

    @Test
    void shouldOnlyInspectForeignContainer() throws Exception {

        String foreign = """
                {"id":"abc123","status":"running","exitCode":0,\
                "startedAt":"now","labels":{"owner":"somebody"},\
                "limits":{},"networkAttached":true}
                """;

        for (int call = 0; call < 4; call++) {
            docker.on(INSPECT, output(foreign));
        }

        List<WorkloadOutcome> outcomes = List.of(
                runtime.start(SPEC, TIMEOUT),
                runtime.stop(IDENTITY, TIMEOUT),
                runtime.restart(IDENTITY, TIMEOUT),
                runtime.inspect(IDENTITY, TIMEOUT)
        );

        for (WorkloadOutcome outcome : outcomes) {
            assertEquals(
                    failed(WorkloadFailureReason.WORKLOAD_CONFLICT),
                    outcome
            );
        }

        docker.assertFinished();
    }

    @Test
    void shouldNotStartContainerWithDifferentSpecification()
            throws Exception {

        docker.on(INSPECT, container("exited", FIRST_START));

        WorkloadSpec changed = new WorkloadSpec(
                IDENTITY,
                SPEC.image(),
                new ResourceLimits(500, 64),
                SPEC.ports()
        );

        assertEquals(
                failed(WorkloadFailureReason.WORKLOAD_CONFLICT),
                runtime.start(changed, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldNotAcceptLimitsChangedOutsideCloudForge()
            throws Exception {

        String changed = container("running", FIRST_START)
                .output()
                .replace(
                        "\"memoryBytes\":67108864",
                        "\"memoryBytes\":134217728"
                );

        docker.on(INSPECT, output(changed));

        assertEquals(
                failed(WorkloadFailureReason.WORKLOAD_CONFLICT),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    // ========================================================
    // D. Docker unavailable or lost
    // ========================================================

    @Test
    void shouldReportUnavailableDockerBeforeAnyChange()
            throws Exception {

        List<DockerCommandResult> failures = List.of(
                connectionError(),
                DockerCommandResult.notStarted()
        );

        for (DockerCommandResult failure : failures) {

            for (int call = 0; call < 4; call++) {
                docker.on(INSPECT, failure);
            }

            List<WorkloadOutcome> outcomes = List.of(
                    runtime.start(SPEC, TIMEOUT),
                    runtime.stop(IDENTITY, TIMEOUT),
                    runtime.restart(IDENTITY, TIMEOUT),
                    runtime.inspect(IDENTITY, TIMEOUT)
            );

            for (WorkloadOutcome outcome : outcomes) {
                assertEquals(
                        failed(WorkloadFailureReason
                                .RUNTIME_UNAVAILABLE),
                        outcome
                );
            }
        }

        docker.assertFinished();
    }

    @Test
    void shouldNotClaimFailureWhenDockerIsLostDuringChange()
            throws Exception {

        WorkloadOutcome connectionLost = uncertain(
                WorkloadUncertaintyReason.CONNECTION_LOST
        );

        docker.on(INSPECT, absent())
                .on(IMAGE_INSPECT, success())
                .on(CREATE, connectionError())
                .on(INSPECT, connectionError());

        assertEquals(
                connectionLost,
                runtime.start(SPEC, TIMEOUT)
        );

        docker.on(INSPECT, container("created", FIRST_START))
                .on(START, connectionError())
                .on(INSPECT, connectionError());

        assertEquals(
                connectionLost,
                runtime.start(SPEC, TIMEOUT)
        );

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, connectionError())
                .on(INSPECT, connectionError());

        assertEquals(
                connectionLost,
                runtime.stop(IDENTITY, TIMEOUT)
        );

        docker.on(INSPECT, container("running", FIRST_START))
                .on(RESTART, connectionError())
                .on(INSPECT, connectionError());

        assertEquals(
                connectionLost,
                runtime.restart(IDENTITY, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldTrustObservedStateOverCommandError()
            throws Exception {

        // The response was lost, but the container did start.
        docker.on(INSPECT, container("created", FIRST_START))
                .on(START, connectionError())
                .on(INSPECT, container("running", SECOND_START));

        assertEquals(
                succeeded(WorkloadState.RUNNING),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    // ========================================================
    // E. Time limit
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6})
    void shouldEndStartAtFirstTimeout(int timedOutStep)
            throws Exception {

        List<String> commands = List.of(
                INSPECT, IMAGE_INSPECT, PULL, CREATE,
                INSPECT, START, INSPECT
        );

        List<DockerCommandResult> results = List.of(
                absent(),
                error("No such image: nginx"),
                success(),
                success(),
                container("created", FIRST_START),
                success(),
                container("running", SECOND_START)
        );

        for (int step = 0; step < timedOutStep; step++) {
            docker.on(commands.get(step), results.get(step));
        }

        docker.on(
                commands.get(timedOutStep),
                DockerCommandResult.timeout()
        );

        assertEquals(
                uncertain(WorkloadUncertaintyReason.TIMED_OUT),
                runtime.start(SPEC, TIMEOUT)
        );

        docker.assertFinished();
    }

    @Test
    void shouldReportTimeoutOfStopAndRestart() throws Exception {

        WorkloadOutcome timedOut = uncertain(
                WorkloadUncertaintyReason.TIMED_OUT
        );

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, DockerCommandResult.timeout());

        assertEquals(timedOut, runtime.stop(IDENTITY, TIMEOUT));

        docker.on(INSPECT, container("running", FIRST_START))
                .on(RESTART, DockerCommandResult.timeout());

        assertEquals(timedOut, runtime.restart(IDENTITY, TIMEOUT));

        docker.assertFinished();
    }

    @Test
    void shouldShareOneTimeBudgetBetweenCommands()
            throws Exception {

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, success())
                .on(INSPECT, container("exited", FIRST_START));

        runtime.stop(IDENTITY, TIMEOUT);

        Duration previous = TIMEOUT;

        for (Duration allowed : docker.timeouts) {
            assertTrue(allowed.compareTo(previous) < 0);
            previous = allowed;
        }
    }

    // ========================================================
    // F. Unverifiable responses
    // ========================================================

    @Test
    void shouldNotGuessFromUnverifiableInspection()
            throws Exception {

        String running = container("running", FIRST_START).output();

        List<DockerCommandResult> responses = List.of(
                output("not a container description"),
                container("paused", FIRST_START),
                container("removing", FIRST_START),
                DockerCommandResult.completed(0, running, "", true)
        );

        for (DockerCommandResult response : responses) {

            docker.on(INSPECT, response);

            assertEquals(
                    uncertain(WorkloadUncertaintyReason
                            .UNVERIFIABLE_RESPONSE),
                    runtime.inspect(IDENTITY, TIMEOUT)
            );
        }

        docker.assertFinished();
    }

    // ========================================================
    // G. Diagnostics
    // ========================================================

    @Test
    void shouldLogBoundedSingleLineDiagnostics()
            throws Exception {

        docker.on(INSPECT, container("running", FIRST_START))
                .on(STOP, error("first\r\n\u001b[31msecond"
                        + "x".repeat(5_000)))
                .on(INSPECT, container("running", FIRST_START));

        runtime.stop(IDENTITY, TIMEOUT);

        assertEquals(1, messages.size());

        String message = messages.getFirst();

        assertTrue(message.startsWith(
                "Docker command failed; operation=container stop"
                        + "; status=COMPLETED; exitCode=1"
                        + "; message=first [31msecondx"
        ));
        assertTrue(message.length() < 700);
        assertTrue(message.chars()
                .noneMatch(Character::isISOControl));
    }

    @Test
    void shouldNotLogExpectedAbsence() throws Exception {

        docker.on(INSPECT, absent());

        assertEquals(
                new WorkloadOutcome.Succeeded(
                        WorkloadObservation.absent(IDENTITY)
                ),
                runtime.stop(IDENTITY, TIMEOUT)
        );

        assertTrue(messages.isEmpty());
    }

    // ========================================================
    // H. Listing
    // ========================================================

    @Test
    void shouldListWorkloadsOfTheNode() throws Exception {

        UUID other = UUID.randomUUID();

        docker.on(LIST, output(FIRST_ID + "\n" + SECOND_ID + "\n"))
                .on(INSPECT, listed(FIRST_ID, IDENTITY.workloadId(),
                        "running", 0))
                .on(INSPECT, listed(SECOND_ID, other, "exited", 137));

        assertEquals(
                new WorkloadListing.Listed(List.of(
                        new WorkloadObservation(IDENTITY,
                                WorkloadState.RUNNING, FIRST_ID, null),
                        new WorkloadObservation(
                                new WorkloadIdentity(
                                        IDENTITY.nodeId(), other, 1),
                                WorkloadState.EXITED, SECOND_ID, 137)
                )),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );

        docker.assertFinished();

        List<String> expected = new ArrayList<>(List.of(
                "container", "ls", "--all", "--no-trunc", "--quiet"));
        expected.addAll(
                DockerContainerDefinition.nodeFilters(IDENTITY.nodeId()));

        assertEquals(expected, docker.calls.get(0));
        assertEquals(FIRST_ID, docker.calls.get(1).get(4));
    }

    @Test
    void shouldListNothingWithoutContainers() throws Exception {

        docker.on(LIST, output(""));

        assertEquals(
                new WorkloadListing.Listed(List.of()),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );
        docker.assertFinished();
    }

    @Test
    void shouldSkipContainerRemovedAfterListing() throws Exception {

        docker.on(LIST, output(FIRST_ID + "\n" + SECOND_ID))
                .on(INSPECT, error("Error response from daemon:"
                        + " No such container: " + FIRST_ID))
                .on(INSPECT, listed(SECOND_ID, IDENTITY.workloadId(),
                        "created", 0));

        assertEquals(
                new WorkloadListing.Listed(List.of(
                        new WorkloadObservation(IDENTITY,
                                WorkloadState.CREATED, SECOND_ID, null))),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );
    }

    /**
     * Such a container exists, so its workload is not absent.
     */
    @ParameterizedTest
    @ValueSource(strings = {"paused", "restarting", "removing", "dead"})
    void shouldNotReportPassingState(String status) throws Exception {

        docker.on(LIST, output(FIRST_ID))
                .on(INSPECT, listed(FIRST_ID, IDENTITY.workloadId(),
                        status, 0));

        assertEquals(
                new WorkloadListing.Listed(List.of(), List.of(IDENTITY)),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );
    }

    @Test
    void shouldNotChooseBetweenContainersOfOneWorkload()
            throws Exception {

        docker.on(LIST, output(FIRST_ID + "\n" + SECOND_ID))
                .on(INSPECT, listed(FIRST_ID, IDENTITY.workloadId(),
                        "running", 0))
                .on(INSPECT, listed(SECOND_ID, IDENTITY.workloadId(),
                        "exited", 0));

        assertEquals(
                new WorkloadListing.Listed(List.of(), List.of(IDENTITY)),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );
        assertEquals(
                List.of("Workload state undetermined"
                        + "; reason=SEVERAL_CONTAINERS; workloadId="
                        + IDENTITY.workloadId()),
                messages
        );
    }

    @Test
    void shouldCountContainerOfOtherNodeAsUnidentified()
            throws Exception {

        docker.on(LIST, output(FIRST_ID))
                .on(INSPECT, listed(FIRST_ID, IDENTITY.workloadId(),
                        "running", 0));

        assertEquals(
                new WorkloadListing.Listed(List.of(), List.of(), 1),
                runtime.list(UUID.randomUUID(), TIMEOUT)
        );
    }

    /**
     * Such a container may use resources of the node, so it is
     * counted although it belongs to no workload.
     */
    @Test
    void shouldCountContainerWithoutWorkloadIdentity() throws Exception {

        String broken = listed(SECOND_ID, IDENTITY.workloadId(),
                "running", 0)
                .output()
                .replace("\"com.cloudforge.generation\":\"1\"",
                        "\"com.cloudforge.generation\":\"one\"");

        docker.on(LIST, output(FIRST_ID + "\n" + SECOND_ID))
                .on(INSPECT, listed(FIRST_ID, IDENTITY.workloadId(),
                        "exited", 0))
                .on(INSPECT, output(broken));

        WorkloadListing.Listed listing = (WorkloadListing.Listed)
                runtime.list(IDENTITY.nodeId(), TIMEOUT);

        assertEquals(1, listing.observations().size());
        assertEquals(List.of(), listing.undetermined());
        assertEquals(1, listing.unidentified());
    }

    @Test
    void shouldNotGuessFromUnreadableListing() throws Exception {

        docker.on(LIST, output(FIRST_ID + "\nabc123"))
                .on(LIST, DockerCommandResult.completed(
                        0, FIRST_ID, "", true))
                .on(LIST, output(FIRST_ID))
                .on(INSPECT, output("{"))
                .on(LIST, output(FIRST_ID))
                .on(INSPECT, listed(SECOND_ID, IDENTITY.workloadId(),
                        "running", 0))
                .on(LIST, output(FIRST_ID))
                .on(INSPECT, DockerCommandResult.completed(
                        0, "{", "", true));

        for (int attempt = 0; attempt < 5; attempt++) {
            assertEquals(
                    new WorkloadListing.Unavailable(
                            WorkloadListing.Problem
                                    .UNVERIFIABLE_RESPONSE),
                    runtime.list(IDENTITY.nodeId(), TIMEOUT)
            );
        }

        docker.assertFinished();
    }

    @Test
    void shouldReportUnavailableDockerWhileListing() throws Exception {

        docker.on(LIST, connectionError())
                .on(LIST, DockerCommandResult.timeout())
                .on(LIST, output(FIRST_ID))
                .on(INSPECT, connectionError())
                .on(LIST, output(FIRST_ID))
                .on(INSPECT, DockerCommandResult.timeout());

        for (WorkloadListing.Problem problem : List.of(
                WorkloadListing.Problem.RUNTIME_UNAVAILABLE,
                WorkloadListing.Problem.TIMED_OUT,
                WorkloadListing.Problem.RUNTIME_UNAVAILABLE,
                WorkloadListing.Problem.TIMED_OUT)) {
            assertEquals(
                    new WorkloadListing.Unavailable(problem),
                    runtime.list(IDENTITY.nodeId(), TIMEOUT)
            );
        }

        docker.assertFinished();
    }

    // ========================================================
    // I. Scripted responses
    // ========================================================

    private static WorkloadOutcome succeeded(WorkloadState state) {
        return new WorkloadOutcome.Succeeded(
                new WorkloadObservation(
                        IDENTITY,
                        state,
                        "abc123",
                        state == WorkloadState.EXITED ? 0 : null
                )
        );
    }

    private static WorkloadOutcome failed(
            WorkloadFailureReason reason
    ) {
        return new WorkloadOutcome.Failed(reason);
    }

    private static WorkloadOutcome uncertain(
            WorkloadUncertaintyReason reason
    ) {
        return new WorkloadOutcome.Uncertain(reason);
    }

    private static DockerCommandResult success() {
        return output("");
    }

    private static DockerCommandResult output(String output) {
        return DockerCommandResult.completed(0, output, "", false);
    }

    private static DockerCommandResult error(String message) {
        return DockerCommandResult.completed(1, "", message, false);
    }

    private static DockerCommandResult absent() {
        return error("Error response from daemon:"
                + " No such container: cloudforge-"
                + IDENTITY.workloadId());
    }

    private static DockerCommandResult nameConflict() {
        return error("Error response from daemon: Conflict."
                + " The container name \"/cloudforge-"
                + IDENTITY.workloadId()
                + "\" is already in use by container \"abc123\"");
    }

    private static DockerCommandResult connectionError() {
        return error("failed to connect to the docker API at"
                + " unix:///var/run/docker.sock");
    }

    private static DockerCommandResult container(
            String status,
            String startedAt
    ) {
        return container(
                status,
                startedAt,
                true,
                status.equals("running")
                        ? REQUESTED_PORTS
                        : "{}"
        );
    }

    /** A container that lost its network and its ports. */
    private static DockerCommandResult detached(
            String status,
            String startedAt
    ) {
        return container(status, startedAt, false, "{}");
    }

    private static DockerCommandResult container(
            String status,
            String startedAt,
            boolean networkAttached,
            String publishedPorts
    ) {
        return output("""
                {"id":"abc123","status":"%s","exitCode":0,\
                "startedAt":"%s","labels":{\
                "com.cloudforge.managed":"true",\
                "com.cloudforge.node-id":"%s",\
                "com.cloudforge.workload-id":"%s",\
                "com.cloudforge.generation":"1",\
                "com.cloudforge.spec-fingerprint":"%s"},\
                "limits":{"nanoCpus":250000000,\
                "memoryBytes":67108864,\
                "memorySwapBytes":67108864,\
                "processes":256},\
                "networkAttached":%s,\
                "requestedPorts":%s,\
                "publishedPorts":%s}
                """.formatted(
                status,
                startedAt,
                IDENTITY.nodeId(),
                IDENTITY.workloadId(),
                DockerContainerDefinition.fingerprint(SPEC),
                networkAttached,
                REQUESTED_PORTS,
                publishedPorts
        ));
    }

    /** A listed container of a workload of this node. */
    private static DockerCommandResult listed(
            String containerId,
            UUID workloadId,
            String status,
            int exitCode
    ) {
        return output("""
                {"id":"%s","status":"%s","exitCode":%d,\
                "startedAt":"%s","labels":{\
                "com.cloudforge.managed":"true",\
                "com.cloudforge.node-id":"%s",\
                "com.cloudforge.workload-id":"%s",\
                "com.cloudforge.generation":"1"},\
                "limits":{"nanoCpus":250000000,\
                "memoryBytes":67108864,\
                "memorySwapBytes":67108864,\
                "processes":256},\
                "networkAttached":true,\
                "requestedPorts":{},\
                "publishedPorts":{}}
                """.formatted(
                containerId,
                status,
                exitCode,
                FIRST_START,
                IDENTITY.nodeId(),
                workloadId
        ));
    }

    /**
     * Returns prepared results in order and fails on any
     * command that was not expected at that point.
     */
    private static final class ScriptedDocker
            implements DockerCommandRunner {

        private record Step(
                String command,
                DockerCommandResult result
        ) {
        }

        private final Deque<Step> steps = new ArrayDeque<>();

        private final List<List<String>> calls =
                new ArrayList<>();

        private final List<Duration> timeouts =
                new ArrayList<>();

        ScriptedDocker on(
                String command,
                DockerCommandResult result
        ) {
            steps.add(new Step(command, result));
            return this;
        }

        @Override
        public DockerCommandResult run(
                List<String> arguments,
                Duration timeout
        ) {
            String command =
                    arguments.get(0) + " " + arguments.get(1);

            assertFalse(
                    steps.isEmpty(),
                    () -> "Unexpected command: " + command
            );

            Step step = steps.remove();

            assertEquals(step.command(), command);

            calls.add(arguments);
            timeouts.add(timeout);

            return step.result();
        }

        void assertFinished() {
            assertEquals(List.of(), List.copyOf(steps));
        }
    }
}
