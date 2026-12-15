package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadRuntimeContract;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.agent.workload.WorkloadUncertaintyReason;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.cloudforge.agent.workload.WorkloadRuntimeContract.assertFailed;
import static com.cloudforge.agent.workload.WorkloadRuntimeContract.observed;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the workload runtime contract against real Docker.
 *
 * Every container carries a label unique to this test run.
 * Cleanup removes only those containers, so anything else on
 * the Docker host stays untouched.
 *
 * Enabled by scripts/verify-docker-runtime.sh.
 */
@EnabledOnOs(OS.LINUX)
@EnabledIfSystemProperty(
        named = "cloudforge.docker.enabled",
        matches = "true"
)
class DockerWorkloadRuntimeIntegrationTest
        implements WorkloadRuntimeContract {

    private static final UUID TEST_NODE_ID = UUID.randomUUID();

    private static final String FOREIGN_LABEL =
            "com.cloudforge.test-run=" + TEST_NODE_ID;

    private static final ImageReference IMAGE =
            new ImageReference("nginx:alpine");

    private static final Duration IMAGE_PULL_TIMEOUT =
            Duration.ofMinutes(5);

    private static final DockerCli DOCKER = new DockerCli();

    private final DockerWorkloadRuntime runtime = newRuntime();

    @Override
    public WorkloadRuntime runtime() {
        return runtime;
    }

    @Override
    public WorkloadSpec newSpec() {
        return spec(IMAGE, freePort());
    }

    /**
     * Downloads the image through the adapter once, so that
     * network speed does not affect the individual tests.
     */
    @BeforeAll
    static void startFirstWorkload() throws InterruptedException {

        WorkloadOutcome outcome = newRuntime().start(
                spec(IMAGE, freePort()),
                IMAGE_PULL_TIMEOUT
        );

        assertEquals(
                WorkloadState.RUNNING,
                observed(outcome).state()
        );

        removeTestContainers();
    }

    @AfterEach
    void cleanUp() throws InterruptedException {
        removeTestContainers();
    }

    // ========================================================
    // A. Running workload
    // ========================================================

    @Test
    void shouldServeHttpWithinEnforcedLimits() throws Exception {

        WorkloadSpec spec = newSpec();
        String name = containerName(spec);

        observed(runtime.start(spec, TIMEOUT));

        assertEquals(200, awaitHttpStatus(spec));

        // Values the Linux kernel enforces on the container.
        assertEquals(
                List.of("25000 100000", "67108864", "0", "256"),
                docker(
                        "container", "exec", name, "cat",
                        "/sys/fs/cgroup/cpu.max",
                        "/sys/fs/cgroup/memory.max",
                        "/sys/fs/cgroup/memory.swap.max",
                        "/sys/fs/cgroup/pids.max"
                ).lines().toList()
        );

        assertEquals(
                "127.0.0.1 no [no-new-privileges] json-file",
                docker(
                        "container", "inspect", "--format",
                        "{{(index (index .HostConfig.PortBindings"
                                + " \"80/tcp\") 0).HostIp}}"
                                + " {{.HostConfig.RestartPolicy.Name}}"
                                + " {{.HostConfig.SecurityOpt}}"
                                + " {{.HostConfig.LogConfig.Type}}",
                        name
                ).strip()
        );
    }

    @Test
    void shouldApplySmallestAcceptedLimits() throws Exception {

        WorkloadSpec smallest = spec(
                new ResourceLimits(
                        ResourceLimits.MIN_CPU_MILLICORES,
                        ResourceLimits.MIN_MEMORY_MIB
                )
        );

        // The server may not fit into this little memory. Only
        // the accepted configuration matters here.
        runtime.start(smallest, TIMEOUT);

        assertEquals(
                "10000000 6291456 6291456 256",
                docker(
                        "container", "inspect", "--format",
                        "{{.HostConfig.NanoCpus}}"
                                + " {{.HostConfig.Memory}}"
                                + " {{.HostConfig.MemorySwap}}"
                                + " {{.HostConfig.PidsLimit}}",
                        containerName(smallest)
                ).strip()
        );
    }

    @Test
    void shouldNotAcceptLimitsChangedOutsideCloudForge()
            throws Exception {

        WorkloadSpec spec = newSpec();

        WorkloadObservation running =
                observed(runtime.start(spec, TIMEOUT));

        docker(
                "container", "update",
                "--memory", "96m", "--memory-swap", "96m",
                containerName(spec)
        );

        assertFailed(
                WorkloadFailureReason.WORKLOAD_CONFLICT,
                runtime.start(spec, TIMEOUT)
        );

        assertEquals(
                running,
                observed(runtime.inspect(spec.identity(), TIMEOUT))
        );
    }

    // ========================================================
    // B. Definitive failures
    // ========================================================

    @Test
    void shouldRejectMoreCpusThanTheNodeHas() throws Exception {

        WorkloadSpec oversized = spec(
                new ResourceLimits(
                        ResourceLimits.MAX_CPU_MILLICORES,
                        64
                )
        );

        assertFailed(
                WorkloadFailureReason.RUNTIME_ERROR,
                runtime.start(oversized, TIMEOUT)
        );

        assertEquals(
                WorkloadState.ABSENT,
                observed(runtime.inspect(
                        oversized.identity(),
                        TIMEOUT
                )).state()
        );
    }

    @Test
    void shouldRecoverAfterPortConflict() throws Exception {

        WorkloadSpec first = newSpec();

        WorkloadSpec second = spec(
                IMAGE,
                first.ports().getFirst().hostPort()
        );

        WorkloadObservation running =
                observed(runtime.start(first, TIMEOUT));

        assertFailed(
                WorkloadFailureReason.PORT_UNAVAILABLE,
                runtime.start(second, TIMEOUT)
        );

        assertEquals(
                running,
                observed(runtime.inspect(
                        first.identity(),
                        TIMEOUT
                ))
        );

        // The container left by the failed start is reused.
        WorkloadObservation waiting = observed(
                runtime.inspect(second.identity(), TIMEOUT)
        );
        assertEquals(WorkloadState.CREATED, waiting.state());

        observed(runtime.stop(first.identity(), TIMEOUT));

        WorkloadObservation recovered =
                observed(runtime.start(second, TIMEOUT));

        assertEquals(WorkloadState.RUNNING, recovered.state());
        assertEquals(waiting.runtimeId(), recovered.runtimeId());
        assertEquals(200, awaitHttpStatus(second));
    }

    @Test
    void shouldReportImageThatCannotBePulled() throws Exception {

        // Nothing listens on this port, so no registry exists.
        WorkloadSpec spec = spec(
                new ImageReference("localhost:1/missing:none"),
                freePort()
        );

        assertFailed(
                WorkloadFailureReason.IMAGE_UNAVAILABLE,
                runtime.start(spec, TIMEOUT)
        );

        assertEquals(
                WorkloadObservation.absent(spec.identity()),
                observed(runtime.inspect(spec.identity(), TIMEOUT))
        );
    }

    @Test
    void shouldLeaveForeignContainerUntouched() throws Exception {

        WorkloadSpec spec = newSpec();
        WorkloadIdentity identity = spec.identity();
        String name = containerName(spec);

        // Uses the expected name but has no CloudForge labels.
        docker(
                "container", "run", "--detach",
                "--name", name,
                "--label", FOREIGN_LABEL,
                IMAGE.value()
        );

        String before = describeContainer(name);

        for (WorkloadOutcome outcome : List.of(
                runtime.start(spec, TIMEOUT),
                runtime.stop(identity, TIMEOUT),
                runtime.restart(identity, TIMEOUT),
                runtime.inspect(identity, TIMEOUT)
        )) {
            assertFailed(
                    WorkloadFailureReason.WORKLOAD_CONFLICT,
                    outcome
            );
        }

        assertTrue(before.contains("running"));
        assertEquals(before, describeContainer(name));
    }

    /**
     * Containers without a reportable state are named, so their
     * workloads are not taken for absent.
     */
    @Test
    void shouldListPausedAndDuplicatedWorkloadsAsUndetermined()
            throws Exception {

        WorkloadSpec paused = newSpec();
        WorkloadSpec duplicated = newSpec();
        WorkloadSpec running = newSpec();

        for (WorkloadSpec spec : List.of(paused, duplicated, running)) {
            observed(runtime.start(spec, TIMEOUT));
        }

        docker("container", "pause", containerName(paused));

        // A second container that carries the same identity.
        WorkloadIdentity copy = duplicated.identity();
        docker(
                "container", "create",
                "--label", DockerContainerDefinition.MANAGED_LABEL
                        + "=true",
                "--label", DockerContainerDefinition.NODE_ID_LABEL
                        + "=" + copy.nodeId(),
                "--label", DockerContainerDefinition.WORKLOAD_ID_LABEL
                        + "=" + copy.workloadId(),
                "--label", DockerContainerDefinition.GENERATION_LABEL
                        + "=" + copy.generation(),
                IMAGE.value()
        );

        WorkloadListing.Listed listed = assertInstanceOf(
                WorkloadListing.Listed.class,
                runtime.list(TEST_NODE_ID, TIMEOUT)
        );

        assertEquals(
                List.of(running.identity()),
                listed.observations()
                        .stream()
                        .map(WorkloadObservation::identity)
                        .toList()
        );
        assertEquals(
                Set.of(paused.identity(), duplicated.identity()),
                Set.copyOf(listed.undetermined())
        );
    }

    /**
     * A container with the labels of the node but without a valid
     * workload identity is counted, because it may still use
     * resources of the node.
     */
    @Test
    void shouldCountContainerWithoutWorkloadIdentity() throws Exception {

        WorkloadSpec running = newSpec();
        observed(runtime.start(running, TIMEOUT));

        docker(
                "container", "create",
                "--label", DockerContainerDefinition.MANAGED_LABEL
                        + "=true",
                "--label", DockerContainerDefinition.NODE_ID_LABEL
                        + "=" + TEST_NODE_ID,
                "--label", DockerContainerDefinition.WORKLOAD_ID_LABEL
                        + "=not-a-workload",
                "--label", DockerContainerDefinition.GENERATION_LABEL
                        + "=1",
                IMAGE.value()
        );

        WorkloadListing.Listed listed = assertInstanceOf(
                WorkloadListing.Listed.class,
                runtime.list(TEST_NODE_ID, TIMEOUT)
        );

        assertEquals(
                List.of(running.identity()),
                listed.observations()
                        .stream()
                        .map(WorkloadObservation::identity)
                        .toList()
        );
        assertEquals(List.of(), listed.undetermined());
        assertEquals(1, listed.unidentified());
    }

    // ========================================================
    // C. Unavailable Docker and time limit
    // ========================================================

    @Test
    void shouldReportUnreachableDocker() throws Exception {

        WorkloadRuntime unreachable = new DockerWorkloadRuntime(
                new DockerCli(
                        "/usr/bin/docker",
                        "unix:///nonexistent/docker.sock"
                ),
                System.out::println
        );

        assertFailed(
                WorkloadFailureReason.RUNTIME_UNAVAILABLE,
                unreachable.start(newSpec(), TIMEOUT)
        );
    }

    @Test
    void shouldReportExceededTimeLimitAsUncertain()
            throws Exception {

        WorkloadSpec spec = newSpec();

        assertEquals(
                new WorkloadOutcome.Uncertain(
                        WorkloadUncertaintyReason.TIMED_OUT
                ),
                runtime.start(spec, Duration.ofMillis(1))
        );
    }

    // ========================================================
    // D. Concurrency, lost responses and restart
    // ========================================================

    /**
     * Independent instances share nothing but Docker, like an
     * abandoned execution attempt and its replacement.
     */
    @Test
    void shouldCreateOneContainerForConcurrentStarts()
            throws Exception {

        // Repeated, because the interleaving is random.
        for (int round = 0; round < 5; round++) {

            WorkloadSpec spec = newSpec();

            Set<WorkloadOutcome> outcomes =
                    startConcurrently(spec, 6);

            assertEquals(
                    Set.of(new WorkloadOutcome.Succeeded(observed(
                            runtime.inspect(
                                    spec.identity(),
                                    TIMEOUT
                            )
                    ))),
                    outcomes
            );
            assertEquals(1, countContainers(spec));
            assertEquals(200, awaitHttpStatus(spec));
        }
    }

    private static Set<WorkloadOutcome> startConcurrently(
            WorkloadSpec spec,
            int callers
    ) throws Exception {

        CyclicBarrier barrier = new CyclicBarrier(callers);
        Set<WorkloadOutcome> outcomes = new HashSet<>();

        try (ExecutorService executor =
                Executors.newFixedThreadPool(callers)) {

            List<Future<WorkloadOutcome>> results =
                    new ArrayList<>();

            for (int caller = 0; caller < callers; caller++) {
                results.add(executor.submit(() -> {
                    barrier.await();
                    return newRuntime().start(spec, TIMEOUT);
                }));
            }

            for (Future<WorkloadOutcome> result : results) {
                outcomes.add(result.get());
            }
        }

        return outcomes;
    }

    @Test
    void shouldContinueStartAfterLostResponse() throws Exception {

        for (String command : List.of("create", "start")) {

            WorkloadSpec spec = newSpec();

            assertEquals(
                    new WorkloadOutcome.Uncertain(
                            WorkloadUncertaintyReason
                                    .CONNECTION_LOST
                    ),
                    losingConnectionAfter(command)
                            .start(spec, TIMEOUT),
                    command
            );

            String name = containerName(spec);
            String afterLoss = describeContainer(name);

            WorkloadObservation recovered =
                    observed(newRuntime().start(spec, TIMEOUT));

            assertEquals(
                    WorkloadState.RUNNING,
                    recovered.state()
            );
            assertTrue(afterLoss.startsWith(recovered.runtimeId()));
            assertEquals(1, countContainers(spec));

            if (command.equals("start")) {
                // A container that did start is not restarted.
                assertEquals(afterLoss, describeContainer(name));
            }
        }
    }

    @Test
    void shouldObserveEffectOfStopAndRestartAfterLostResponse()
            throws Exception {

        WorkloadSpec spec = newSpec();
        WorkloadIdentity identity = spec.identity();

        WorkloadObservation started =
                observed(runtime.start(spec, TIMEOUT));

        WorkloadOutcome connectionLost =
                new WorkloadOutcome.Uncertain(
                        WorkloadUncertaintyReason.CONNECTION_LOST
                );

        assertEquals(
                connectionLost,
                losingConnectionAfter("stop")
                        .stop(identity, TIMEOUT)
        );
        assertEquals(
                WorkloadState.EXITED,
                observed(newRuntime().inspect(identity, TIMEOUT))
                        .state()
        );

        assertEquals(
                connectionLost,
                losingConnectionAfter("restart")
                        .restart(identity, TIMEOUT)
        );
        assertEquals(
                started,
                observed(newRuntime().inspect(identity, TIMEOUT))
        );
        assertEquals(1, countContainers(spec));
    }

    /**
     * Ends the Docker client at many different points of the
     * operation, as a crashing Agent would.
     */
    @Test
    void shouldConvergeAfterRepeatedlyAbortedStarts()
            throws Exception {

        WorkloadSpec spec = newSpec();

        for (int budget = 50; budget <= 1_500; budget += 145) {

            WorkloadOutcome outcome = newRuntime().start(
                    spec,
                    Duration.ofMillis(budget)
            );

            assertFalse(
                    outcome instanceof WorkloadOutcome.Failed,
                    "Unexpected outcome: " + outcome
            );
        }

        WorkloadObservation started =
                observed(newRuntime().start(spec, TIMEOUT));

        assertEquals(WorkloadState.RUNNING, started.state());
        assertEquals(1, countContainers(spec));
        assertEquals(200, awaitHttpStatus(spec));
    }

    // ========================================================
    // E. Helpers
    // ========================================================

    private static DockerWorkloadRuntime newRuntime() {
        return new DockerWorkloadRuntime(System.out::println);
    }

    /**
     * Executes the named container command for real and then
     * behaves as if Docker had become unreachable.
     */
    private static DockerWorkloadRuntime losingConnectionAfter(
            String command
    ) {
        DockerCommandRunner unreachable = new DockerCli(
                "/usr/bin/docker",
                "unix:///nonexistent/docker.sock"
        );

        AtomicBoolean lost = new AtomicBoolean();

        return new DockerWorkloadRuntime(
                (arguments, timeout) -> {

                    if (!lost.get()) {

                        DockerCommandResult result =
                                DOCKER.run(arguments, timeout);

                        if (!arguments.get(1).equals(command)) {
                            return result;
                        }

                        assertTrue(result.succeeded());
                        lost.set(true);
                    }

                    return unreachable.run(arguments, timeout);
                },
                System.out::println
        );
    }

    private static long countContainers(WorkloadSpec spec)
            throws InterruptedException {
        return docker(
                "container", "ls", "--all", "--quiet",
                "--filter",
                "label=" + DockerContainerDefinition
                        .WORKLOAD_ID_LABEL
                        + "=" + spec.identity().workloadId()
        ).lines().count();
    }

    private static WorkloadSpec spec(
            ImageReference image,
            int hostPort
    ) {
        return spec(
                image,
                new ResourceLimits(250, 64),
                hostPort
        );
    }

    private static WorkloadSpec spec(ResourceLimits limits) {
        return spec(IMAGE, limits, freePort());
    }

    private static WorkloadSpec spec(
            ImageReference image,
            ResourceLimits limits,
            int hostPort
    ) {
        return new WorkloadSpec(
                new WorkloadIdentity(
                        TEST_NODE_ID,
                        UUID.randomUUID(),
                        1
                ),
                image,
                limits,
                List.of(new PortMapping(hostPort, 80))
        );
    }

    private static String containerName(WorkloadSpec spec) {
        return DockerContainerDefinition.containerName(
                spec.identity()
        );
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(
                0,
                1,
                InetAddress.getLoopbackAddress()
        )) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Waits until the server answers, because a running
     * container may need a moment before it accepts requests.
     */
    private static int awaitHttpStatus(WorkloadSpec spec)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:"
                                + spec.ports().getFirst().hostPort()
                                + "/"
                ))
                .timeout(Duration.ofSeconds(5))
                .build();

        Deadline deadline = Deadline.after(Duration.ofSeconds(20));

        try (HttpClient client = HttpClient.newHttpClient()) {

            while (true) {
                try {
                    return client.send(
                            request,
                            HttpResponse.BodyHandlers.discarding()
                    ).statusCode();
                } catch (IOException exception) {
                    assertFalse(
                            deadline.hasPassed(),
                            "Workload did not answer in time"
                    );
                    Thread.sleep(100);
                }
            }
        }
    }

    private static String describeContainer(String name)
            throws InterruptedException {
        return docker(
                "container", "inspect", "--format",
                "{{.Id}} {{.State.Status}} {{.State.StartedAt}}",
                name
        );
    }

    private static void removeTestContainers()
            throws InterruptedException {

        List<String> containers = new ArrayList<>();

        for (String label : List.of(
                DockerContainerDefinition.NODE_ID_LABEL
                        + "=" + TEST_NODE_ID,
                FOREIGN_LABEL
        )) {
            docker(
                    "container", "ls", "--all", "--quiet",
                    "--no-trunc", "--filter", "label=" + label
            ).lines().forEach(containers::add);
        }

        for (String container : containers) {
            docker("container", "rm", "--force", container);
        }
    }

    private static String docker(String... arguments)
            throws InterruptedException {

        DockerCommandResult result = DOCKER.run(
                List.of(arguments),
                TIMEOUT
        );

        assertTrue(
                result.succeeded(),
                () -> "Docker test command failed: "
                        + result.errorOutput()
        );

        return result.output();
    }
}
