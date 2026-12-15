package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.agent.workload.WorkloadUncertaintyReason;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * WorkloadRuntime backed by the local Docker Engine.
 *
 * Docker reports most errors with the same exit code, so an
 * exit code alone never decides an outcome. After every change
 * the container is inspected, and the observed state decides.
 * Error text only selects the reason for a known failure.
 *
 * Containers are never removed here. A container left behind
 * by a failed start is reused by the next start.
 *
 * This class holds no mutable state, so a new instance can
 * continue the work of an earlier one. Concurrent calls rely
 * on Docker, which allows only one container for each name.
 */
public final class DockerWorkloadRuntime
        implements WorkloadRuntime {

    private static final Duration MAX_STOP_GRACE =
            Duration.ofSeconds(10);

    /** Time kept for the steps that follow a graceful stop. */
    private static final Duration STOP_RESERVE =
            Duration.ofSeconds(5);

    /** Containers are created without another network. */
    private static final String DEFAULT_NETWORK = "bridge";

    /** Pause while another caller creates the same container. */
    private static final Duration NAME_CONFLICT_PAUSE =
            Duration.ofMillis(100);

    private static final int MAX_LOGGED_MESSAGE_LENGTH = 500;

    private static final Pattern CONTAINER_ID =
            Pattern.compile("[0-9a-f]{64}");

    private final DockerCommandRunner docker;

    private final Consumer<String> logger;

    public DockerWorkloadRuntime(Consumer<String> logger) {
        this(new DockerCli(), logger);
    }

    DockerWorkloadRuntime(
            DockerCommandRunner docker,
            Consumer<String> logger
    ) {
        this.docker = Objects.requireNonNull(
                docker,
                "Docker command runner is required"
        );
        this.logger = Objects.requireNonNull(
                logger,
                "Workload runtime logger is required"
        );
    }

    // ========================================================
    // A. Start
    // ========================================================

    @Override
    public WorkloadOutcome start(
            WorkloadSpec spec,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(
                spec,
                "Workload specification is required"
        );

        Deadline deadline = Deadline.after(timeout);

        Lookup lookup = find(spec.identity(), deadline, false);

        if (lookup instanceof Lookup.Absent) {
            lookup = create(spec, deadline);
        }

        return switch (lookup) {
            case Lookup.Blocked blocked -> blocked.outcome();
            case Lookup.Found found ->
                    startExisting(spec, found, deadline);
            case Lookup.Absent absent ->
                    throw new IllegalStateException(
                            "Container creation has no outcome"
                    );
        };
    }

    /**
     * Creates the container without starting it.
     *
     * Returns the container to start, or a blocked lookup when
     * the operation must end. The result is never absent.
     */
    private Lookup create(
            WorkloadSpec spec,
            Deadline deadline
    ) throws InterruptedException {

        Optional<WorkloadOutcome> problem =
                ensureImage(spec.image(), deadline);

        if (problem.isPresent()) {
            return new Lookup.Blocked(problem.get());
        }

        while (true) {

            DockerCommandResult result = run(
                    DockerContainerDefinition.createArguments(spec),
                    deadline
            );

            if (result.timedOut()) {
                return new Lookup.Blocked(timedOut());
            }

            // Also needed after a rejected creation: a
            // concurrent caller may have created the workload.
            Lookup lookup = find(spec.identity(), deadline, true);

            if (!(lookup instanceof Lookup.Absent)) {
                return lookup;
            }

            if (!isNameConflict(result)) {
                return new Lookup.Blocked(failed(
                        WorkloadFailureReason.RUNTIME_ERROR
                ));
            }

            // Docker can reserve a name before the container
            // becomes visible. Try again until the other
            // creation is complete or was abandoned. The time
            // budget ends this loop at the latest.
            Thread.sleep(NAME_CONFLICT_PAUSE);
        }
    }

    private static boolean isNameConflict(
            DockerCommandResult result
    ) {
        return result.errorOutput()
                .toLowerCase(Locale.ROOT)
                .contains("is already in use by container");
    }

    private Optional<WorkloadOutcome> ensureImage(
            ImageReference image,
            Deadline deadline
    ) throws InterruptedException {

        DockerCommandResult local = runQuietly(
                List.of(
                        "image", "inspect",
                        "--format", "{{.Id}}",
                        image.value()
                ),
                deadline
        );

        if (local.succeeded()) {
            return Optional.empty();
        }

        if (local.timedOut()) {
            return Optional.of(timedOut());
        }

        DockerCommandResult pull = run(
                List.of("image", "pull", "--quiet", image.value()),
                deadline
        );

        if (pull.timedOut()) {
            return Optional.of(timedOut());
        }

        return pull.succeeded()
                ? Optional.empty()
                : Optional.of(failed(
                        WorkloadFailureReason.IMAGE_UNAVAILABLE
                ));
    }

    private WorkloadOutcome startExisting(
            WorkloadSpec spec,
            Lookup.Found found,
            Deadline deadline
    ) throws InterruptedException {

        if (!DockerContainerDefinition.matches(
                spec,
                found.container()
        )) {
            return failed(WorkloadFailureReason.WORKLOAD_CONFLICT);
        }

        if (found.isRunning()) {
            return found.container().hasRequestedPorts()
                    ? succeeded(found.observation())
                    : failed(WorkloadFailureReason.RUNTIME_ERROR);
        }

        return launch(
                spec.identity(),
                found,
                List.of(
                        "container", "start",
                        DockerContainerDefinition.containerName(
                                spec.identity()
                        )
                ),
                deadline
        );
    }

    // ========================================================
    // B. Stop, restart and inspect
    // ========================================================

    @Override
    public WorkloadOutcome stop(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        requireIdentity(identity);
        Deadline deadline = Deadline.after(timeout);

        Lookup before = find(identity, deadline, false);

        if (!(before instanceof Lookup.Found found
                && found.isRunning())) {
            return describe(identity, before);
        }

        DockerCommandResult result = run(
                List.of(
                        "container", "stop",
                        "-t", stopGraceSeconds(deadline),
                        DockerContainerDefinition.containerName(
                                identity
                        )
                ),
                deadline
        );

        if (result.timedOut()) {
            return timedOut();
        }

        Lookup after = find(identity, deadline, true);

        return after instanceof Lookup.Found stillFound
                && stillFound.isRunning()
                ? failed(WorkloadFailureReason.RUNTIME_ERROR)
                : describe(identity, after);
    }

    @Override
    public WorkloadOutcome restart(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        requireIdentity(identity);
        Deadline deadline = Deadline.after(timeout);

        return switch (find(identity, deadline, false)) {
            case Lookup.Blocked blocked -> blocked.outcome();
            case Lookup.Absent absent ->
                    failed(WorkloadFailureReason.WORKLOAD_ABSENT);
            case Lookup.Found found -> launch(
                    identity,
                    found,
                    List.of(
                            "container", "restart",
                            "-t", stopGraceSeconds(deadline),
                            DockerContainerDefinition
                                    .containerName(identity)
                    ),
                    deadline
            );
        };
    }

    @Override
    public WorkloadOutcome inspect(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {

        requireIdentity(identity);

        return describe(
                identity,
                find(identity, Deadline.after(timeout), false)
        );
    }

    @Override
    public WorkloadListing list(
            UUID nodeId,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(nodeId, "Node ID is required");
        Deadline deadline = Deadline.after(timeout);

        List<String> arguments = new ArrayList<>(List.of(
                "container", "ls",
                "--all", "--no-trunc", "--quiet"
        ));
        arguments.addAll(DockerContainerDefinition.nodeFilters(nodeId));

        DockerCommandResult ids = run(arguments, deadline);

        if (ids.timedOut()) {
            return unavailable(WorkloadListing.Problem.TIMED_OUT);
        }

        if (!ids.succeeded()) {
            return unavailable(
                    WorkloadListing.Problem.RUNTIME_UNAVAILABLE
            );
        }

        List<String> containerIds =
                ids.output().lines().filter(line -> !line.isBlank()).toList();

        if (ids.truncated()
                || !containerIds.stream()
                        .allMatch(id -> CONTAINER_ID.matcher(id).matches())) {
            return unavailable(
                    WorkloadListing.Problem.UNVERIFIABLE_RESPONSE
            );
        }

        Map<UUID, List<ListedContainer>> byWorkload =
                new LinkedHashMap<>();
        int unidentified = 0;

        for (String containerId : containerIds) {

            DockerCommandResult result = runQuietly(
                    List.of(
                            "container", "inspect",
                            "--format", DockerContainer.INSPECT_FORMAT,
                            containerId
                    ),
                    deadline
            );

            if (result.timedOut()) {
                return unavailable(WorkloadListing.Problem.TIMED_OUT);
            }

            if (!result.succeeded()) {

                // Removed after it was listed.
                if (result.errorOutput()
                        .toLowerCase(Locale.ROOT)
                        .contains("no such container")) {
                    continue;
                }

                logFailure("container inspect", result);

                return unavailable(
                        WorkloadListing.Problem.RUNTIME_UNAVAILABLE
                );
            }

            // A container that cannot be read could be any of the
            // workloads, so none of them may be called absent.
            Optional<DockerContainer> container = result.truncated()
                    ? Optional.empty()
                    : DockerContainer.parse(result.output())
                            .filter(parsed ->
                                    parsed.id().equals(containerId));

            if (container.isEmpty()) {
                return unavailable(
                        WorkloadListing.Problem.UNVERIFIABLE_RESPONSE
                );
            }

            Optional<WorkloadIdentity> identity =
                    DockerContainerDefinition.identityOf(
                            nodeId,
                            container.get().labels()
                    );

            // Labels of the node, but no valid workload identity.
            if (identity.isEmpty()) {
                unidentified++;
                continue;
            }

            byWorkload.computeIfAbsent(
                            identity.get().workloadId(),
                            key -> new ArrayList<>()
                    )
                    .add(new ListedContainer(
                            identity.get(),
                            container.get().observe(identity.get())
                    ));
        }

        List<WorkloadObservation> observations = new ArrayList<>();
        List<WorkloadIdentity> undetermined = new ArrayList<>();

        byWorkload.forEach((workloadId, found) -> {

            if (found.size() > 1) {
                logger.accept(
                        "Workload state undetermined"
                                + "; reason=SEVERAL_CONTAINERS"
                                + "; workloadId=" + workloadId
                );
                undetermined.add(found.stream()
                        .map(ListedContainer::identity)
                        .max(Comparator.comparingLong(
                                WorkloadIdentity::generation))
                        .orElseThrow());
                return;
            }

            ListedContainer only = found.get(0);

            only.observation().ifPresentOrElse(
                    observations::add,
                    () -> undetermined.add(only.identity())
            );
        });

        return new WorkloadListing.Listed(
                observations,
                undetermined,
                unidentified
        );
    }

    private record ListedContainer(
            WorkloadIdentity identity,
            Optional<WorkloadObservation> observation
    ) {
    }

    private static WorkloadListing unavailable(
            WorkloadListing.Problem problem
    ) {
        return new WorkloadListing.Unavailable(problem);
    }

    // ========================================================
    // C. Verified state changes
    // ========================================================

    /**
     * Starts or restarts a container and verifies the result.
     *
     * Success requires a running container with its requested
     * ports and a changed start time, which proves that the
     * process is a new one.
     */
    private WorkloadOutcome launch(
            WorkloadIdentity identity,
            Lookup.Found before,
            List<String> arguments,
            Deadline deadline
    ) throws InterruptedException {

        if (!before.container().networkAttached()) {

            DockerCommandResult repair =
                    reconnectNetwork(identity, deadline);

            if (repair.timedOut()) {
                return timedOut();
            }
        }

        DockerCommandResult result = run(arguments, deadline);

        if (result.timedOut()) {
            return timedOut();
        }

        return switch (find(identity, deadline, true)) {

            case Lookup.Blocked blocked -> blocked.outcome();

            case Lookup.Absent absent ->
                    failed(WorkloadFailureReason.WORKLOAD_ABSENT);

            case Lookup.Found after -> {

                if (!after.isRunning()) {
                    yield failed(
                            isPortUnavailable(result)
                                    ? WorkloadFailureReason
                                            .PORT_UNAVAILABLE
                                    : WorkloadFailureReason
                                            .START_FAILED
                    );
                }

                boolean launched = !after.container()
                        .startedAt()
                        .equals(before.container().startedAt());

                yield launched
                        && after.container().hasRequestedPorts()
                        ? succeeded(after.observation())
                        : failed(
                                WorkloadFailureReason.RUNTIME_ERROR
                        );
            }
        };
    }

    /**
     * Restores the network of a container that lost it.
     *
     * Some Docker versions detach a container permanently when
     * its start fails because of a port conflict. Later starts
     * succeed, but the container is not reachable. The result
     * of this repair is verified after the start.
     */
    private DockerCommandResult reconnectNetwork(
            WorkloadIdentity identity,
            Deadline deadline
    ) throws InterruptedException {
        return run(
                List.of(
                        "network", "connect",
                        DEFAULT_NETWORK,
                        DockerContainerDefinition.containerName(
                                identity
                        )
                ),
                deadline
        );
    }

    private static boolean isPortUnavailable(
            DockerCommandResult result
    ) {
        String message = result.errorOutput()
                .toLowerCase(Locale.ROOT);

        return Stream.of(
                "port is already allocated",
                "address already in use",
                "ports are not available"
        ).anyMatch(message::contains);
    }

    /**
     * Limits the graceful stop so that enough time remains to
     * force the stop and inspect the container afterwards.
     */
    private static String stopGraceSeconds(Deadline deadline) {

        long available = deadline.remaining()
                .minus(STOP_RESERVE)
                .toSeconds();

        return Long.toString(Math.clamp(
                available,
                1,
                MAX_STOP_GRACE.toSeconds()
        ));
    }

    // ========================================================
    // D. Container lookup
    // ========================================================

    /**
     * Result of looking for the container of a workload.
     */
    private sealed interface Lookup {

        /** An owned container in a supported state. */
        record Found(
                DockerContainer container,
                WorkloadObservation observation
        ) implements Lookup {

            boolean isRunning() {
                return observation.state()
                        == WorkloadState.RUNNING;
            }
        }

        /** No container uses the workload name. */
        record Absent() implements Lookup {
        }

        /** The operation cannot continue. */
        record Blocked(
                WorkloadOutcome outcome
        ) implements Lookup {
        }
    }

    /**
     * Looks up the container and checks its ownership.
     *
     * @param changeAttempted whether this operation has already
     *        asked Docker to change something. If so, a failed
     *        lookup leaves the effect of that change unknown.
     */
    private Lookup find(
            WorkloadIdentity identity,
            Deadline deadline,
            boolean changeAttempted
    ) throws InterruptedException {

        DockerCommandResult result = runQuietly(
                List.of(
                        "container", "inspect",
                        "--format", DockerContainer.INSPECT_FORMAT,
                        DockerContainerDefinition.containerName(
                                identity
                        )
                ),
                deadline
        );

        if (result.timedOut()) {
            return new Lookup.Blocked(timedOut());
        }

        if (!result.succeeded()) {

            if (result.errorOutput()
                    .toLowerCase(Locale.ROOT)
                    .contains("no such container")) {
                return new Lookup.Absent();
            }

            logFailure("container inspect", result);

            return new Lookup.Blocked(
                    changeAttempted
                            ? uncertain(
                                    WorkloadUncertaintyReason
                                            .CONNECTION_LOST
                            )
                            : failed(
                                    WorkloadFailureReason
                                            .RUNTIME_UNAVAILABLE
                            )
            );
        }

        Optional<DockerContainer> container = result.truncated()
                ? Optional.empty()
                : DockerContainer.parse(result.output());

        if (container.isPresent()
                && !DockerContainerDefinition.isOwnedBy(
                        identity,
                        container.get().labels()
                )) {
            return new Lookup.Blocked(failed(
                    WorkloadFailureReason.WORKLOAD_CONFLICT
            ));
        }

        return container
                .flatMap(value -> value.observe(identity)
                        .<Lookup>map(observation ->
                                new Lookup.Found(
                                        value,
                                        observation
                                )))
                .orElseGet(() -> new Lookup.Blocked(uncertain(
                        WorkloadUncertaintyReason
                                .UNVERIFIABLE_RESPONSE
                )));
    }

    private static WorkloadOutcome describe(
            WorkloadIdentity identity,
            Lookup lookup
    ) {
        return switch (lookup) {
            case Lookup.Blocked blocked -> blocked.outcome();
            case Lookup.Absent absent -> succeeded(
                    WorkloadObservation.absent(identity)
            );
            case Lookup.Found found ->
                    succeeded(found.observation());
        };
    }

    // ========================================================
    // E. Command execution and diagnostics
    // ========================================================

    private DockerCommandResult run(
            List<String> arguments,
            Deadline deadline
    ) throws InterruptedException {

        DockerCommandResult result =
                runQuietly(arguments, deadline);

        if (!result.succeeded()) {
            logFailure(
                    arguments.get(0) + " " + arguments.get(1),
                    result
            );
        }

        return result;
    }

    private DockerCommandResult runQuietly(
            List<String> arguments,
            Deadline deadline
    ) throws InterruptedException {

        Duration remaining = deadline.remaining();

        return remaining.isZero()
                ? DockerCommandResult.timeout()
                : docker.run(arguments, remaining);
    }

    /**
     * Writes a local diagnostic message.
     *
     * Docker error text stays on the node. It is cleaned of
     * control characters and shortened, and command arguments
     * are never logged.
     */
    private void logFailure(
            String operation,
            DockerCommandResult result
    ) {
        String message = result.errorOutput()
                .replaceAll("\\p{Cc}+", " ")
                .strip();

        if (message.length() > MAX_LOGGED_MESSAGE_LENGTH) {
            message = message.substring(
                    0,
                    MAX_LOGGED_MESSAGE_LENGTH
            );
        }

        logger.accept(
                "Docker command failed"
                        + "; operation=" + operation
                        + "; status=" + result.status()
                        + "; exitCode=" + result.exitCode()
                        + "; message=" + message
        );
    }

    // ========================================================
    // F. Outcome factories and validation
    // ========================================================

    private static WorkloadOutcome succeeded(
            WorkloadObservation observation
    ) {
        return new WorkloadOutcome.Succeeded(observation);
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

    private static WorkloadOutcome timedOut() {
        return uncertain(WorkloadUncertaintyReason.TIMED_OUT);
    }

    private static void requireIdentity(
            WorkloadIdentity identity
    ) {
        Objects.requireNonNull(
                identity,
                "Workload identity is required"
        );
    }
}
