package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.ImageReference;
import com.cloudforge.agent.workload.PortMapping;
import com.cloudforge.agent.workload.ResourceLimits;
import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadRuntimeContract;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.agent.workload.WorkloadState;
import com.cloudforge.agent.workload.WorkloadUncertaintyReason;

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
import java.util.List;
import java.util.UUID;

import static com.cloudforge.agent.workload.WorkloadRuntimeContract.assertFailed;
import static com.cloudforge.agent.workload.WorkloadRuntimeContract.observed;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    private final DockerWorkloadRuntime runtime =
            new DockerWorkloadRuntime(System.out::println);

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

        WorkloadOutcome outcome =
                new DockerWorkloadRuntime(System.out::println)
                        .start(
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

    // ========================================================
    // B. Definitive failures
    // ========================================================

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
    // D. Helpers
    // ========================================================

    private static WorkloadSpec spec(
            ImageReference image,
            int hostPort
    ) {
        return new WorkloadSpec(
                new WorkloadIdentity(
                        TEST_NODE_ID,
                        UUID.randomUUID(),
                        1
                ),
                image,
                new ResourceLimits(250, 64),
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
