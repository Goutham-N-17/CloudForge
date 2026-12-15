package com.cloudforge.agent.command.execution.executor;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.command.execution.CommandExecutor;
import com.cloudforge.agent.command.execution.CommandOutcomeUnknownException;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.WorkloadCommandResult;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.common.workload.WorkloadTargetPayload;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Executes one type of workload command with the container
 * runtime of this node.
 */
public final class WorkloadCommandExecutor implements CommandExecutor {

    /** Part of the lease that stays free to report the result. */
    static final Duration REPORT_RESERVE = Duration.ofSeconds(20);

    private final CommandType commandType;

    private final WorkloadRuntime runtime;

    private final Clock clock;

    private final ObjectMapper objectMapper = AgentJson.createMapper();

    public WorkloadCommandExecutor(
            CommandType commandType,
            WorkloadRuntime runtime,
            Clock clock
    ) {
        this.commandType = Objects.requireNonNull(
                commandType,
                "Command type is required"
        );
        this.runtime = Objects.requireNonNull(
                runtime,
                "Workload runtime is required"
        );
        this.clock = Objects.requireNonNull(
                clock,
                "Clock is required"
        );

        if (!commandType.targetsWorkload()) {
            throw new IllegalArgumentException(
                    "A workload command type is required"
            );
        }
    }

    @Override
    public CommandType commandType() {
        return commandType;
    }

    @Override
    public CommandExecutionOutcome execute(
            AgentCommandAssignment assignment
    ) throws InterruptedException {

        if (assignment.commandType() != commandType) {
            throw new IllegalArgumentException(
                    "Incompatible command type"
            );
        }

        // The runtime must finish before another attempt can be
        // allocated for the same command.
        Duration timeout = Duration.between(
                clock.instant(),
                assignment.leaseExpiresAt()
        ).minus(REPORT_RESERVE);

        if (!timeout.isPositive()) {
            throw new CommandOutcomeUnknownException(
                    "INSUFFICIENT_LEASE_TIME"
            );
        }

        try {
            return outcome(run(assignment, timeout));
        } catch (JsonProcessingException exception) {
            return CommandExecutionOutcome.failed(
                    "INVALID_PAYLOAD",
                    "Command payload rejected"
            );
        }
    }

    private WorkloadOutcome run(
            AgentCommandAssignment assignment,
            Duration timeout
    ) throws JsonProcessingException, InterruptedException {

        if (commandType == CommandType.WORKLOAD_START) {

            WorkloadStartPayload payload = objectMapper.treeToValue(
                    assignment.payload(),
                    WorkloadStartPayload.class
            );

            return runtime.start(
                    new WorkloadSpec(
                            new WorkloadIdentity(
                                    assignment.nodeId(),
                                    payload.workloadId(),
                                    payload.generation()
                            ),
                            new ImageReference(payload.image()),
                            payload.limits(),
                            payload.port() == null
                                    ? List.of()
                                    : List.of(payload.port())
                    ),
                    timeout
            );
        }

        WorkloadTargetPayload payload = objectMapper.treeToValue(
                assignment.payload(),
                WorkloadTargetPayload.class
        );

        WorkloadIdentity identity = new WorkloadIdentity(
                assignment.nodeId(),
                payload.workloadId(),
                payload.generation()
        );

        return commandType == CommandType.WORKLOAD_STOP
                ? runtime.stop(identity, timeout)
                : runtime.restart(identity, timeout);
    }

    private CommandExecutionOutcome outcome(WorkloadOutcome outcome) {

        return switch (outcome) {

            case WorkloadOutcome.Succeeded succeeded ->
                    CommandExecutionOutcome.succeeded(
                            objectMapper.valueToTree(
                                    new WorkloadCommandResult(
                                            succeeded.observation()
                                                    .state()
                                    )
                            )
                    );

            case WorkloadOutcome.Failed failed ->
                    CommandExecutionOutcome.failed(
                            failed.reason().name(),
                            "Workload command failed"
                    );

            case WorkloadOutcome.Uncertain uncertain ->
                    throw new CommandOutcomeUnknownException(
                            uncertain.reason().name()
                    );
        };
    }
}
