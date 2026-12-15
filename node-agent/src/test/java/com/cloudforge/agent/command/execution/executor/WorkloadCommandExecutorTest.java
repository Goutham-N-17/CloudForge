package com.cloudforge.agent.command.execution.executor;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.command.execution.CommandOutcomeUnknownException;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.agent.workload.WorkloadUncertaintyReason;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkloadCommandExecutorTest {

    private static final Instant NOW =
            Instant.parse("2026-12-14T10:00:00Z");

    /** Five minutes of lease without the reserve. */
    private static final Duration TIMEOUT = Duration.ofSeconds(280);

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    3
            );

    private final WorkloadRuntime runtime =
            mock(WorkloadRuntime.class);

    // ========================================================
    // A. Runtime calls
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldStartWorkloadFromPayload(boolean withPort)
            throws InterruptedException {

        WorkloadSpec expected = new WorkloadSpec(
                IDENTITY,
                new ImageReference("nginx:alpine"),
                new ResourceLimits(250, 64),
                withPort
                        ? List.of(new PortMapping(18080, 80))
                        : List.of()
        );

        when(runtime.start(expected, TIMEOUT))
                .thenReturn(succeeded(WorkloadState.RUNNING));

        ObjectNode payload = startPayload();

        if (!withPort) {
            payload.putNull("port");
        }

        assertSucceeded(
                "RUNNING",
                execute(CommandType.WORKLOAD_START, payload)
        );
    }

    @Test
    void shouldStopWorkload() throws InterruptedException {

        when(runtime.stop(IDENTITY, TIMEOUT))
                .thenReturn(succeeded(WorkloadState.EXITED));

        assertSucceeded("EXITED", execute(
                CommandType.WORKLOAD_STOP,
                targetPayload()
        ));
    }

    @Test
    void shouldRestartWorkload() throws InterruptedException {

        when(runtime.restart(IDENTITY, TIMEOUT))
                .thenReturn(succeeded(WorkloadState.RUNNING));

        assertSucceeded("RUNNING", execute(
                CommandType.WORKLOAD_RESTART,
                targetPayload()
        ));
    }

    // ========================================================
    // B. Outcomes
    // ========================================================

    @ParameterizedTest
    @EnumSource(WorkloadFailureReason.class)
    void shouldReportFailureReasonAsErrorCode(
            WorkloadFailureReason reason
    ) throws InterruptedException {

        when(runtime.start(any(), any()))
                .thenReturn(new WorkloadOutcome.Failed(reason));

        CommandExecutionOutcome outcome = execute(
                CommandType.WORKLOAD_START,
                startPayload()
        );

        assertFalse(outcome.isSucceeded());
        assertEquals(reason.name(), outcome.errorCode());
    }

    @ParameterizedTest
    @EnumSource(WorkloadUncertaintyReason.class)
    void shouldNotReportUncertainOutcome(
            WorkloadUncertaintyReason reason
    ) throws InterruptedException {

        when(runtime.stop(any(), any()))
                .thenReturn(new WorkloadOutcome.Uncertain(reason));

        assertEquals(reason.name(), assertThrows(
                CommandOutcomeUnknownException.class,
                () -> execute(
                        CommandType.WORKLOAD_STOP,
                        targetPayload()
                )
        ).getMessage());
    }

    // ========================================================
    // C. Rejected assignments
    // ========================================================

    @Test
    void shouldRejectInvalidPayloadBeforeRuntimeCall()
            throws InterruptedException {

        ObjectNode invalidLimits = startPayload();
        invalidLimits.withObject("/limits").put("memoryMib", 0);

        for (ObjectNode payload : List.of(
                targetPayload(),
                startPayload().put("privileged", true),
                startPayload().put("image", "--privileged"),
                invalidLimits
        )) {
            assertEquals("INVALID_PAYLOAD", execute(
                    CommandType.WORKLOAD_START,
                    payload
            ).errorCode());
        }

        verifyNoInteractions(runtime);
    }

    @Test
    void shouldNotStartWithoutTimeToReport()
            throws InterruptedException {

        WorkloadCommandExecutor executor = executor(
                CommandType.WORKLOAD_STOP
        );

        assertThrows(
                CommandOutcomeUnknownException.class,
                () -> executor.execute(assignment(
                        CommandType.WORKLOAD_STOP,
                        targetPayload(),
                        Duration.ofSeconds(20)
                ))
        );
        verifyNoInteractions(runtime);

        when(runtime.stop(any(), any()))
                .thenReturn(succeeded(WorkloadState.EXITED));
        executor.execute(assignment(
                CommandType.WORKLOAD_STOP,
                targetPayload(),
                Duration.ofSeconds(21)
        ));
        verify(runtime).stop(
                eq(IDENTITY),
                eq(Duration.ofSeconds(1))
        );
    }

    @Test
    void shouldAcceptOnlyItsOwnCommandType() {

        assertThrows(
                IllegalArgumentException.class,
                () -> executor(CommandType.NO_OP)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> executor(CommandType.WORKLOAD_STOP).execute(
                        assignment(
                                CommandType.WORKLOAD_RESTART,
                                targetPayload(),
                                Duration.ofMinutes(5)
                        )
                )
        );
        verifyNoInteractions(runtime);
    }

    // ========================================================
    // D. Helpers
    // ========================================================

    private CommandExecutionOutcome execute(
            CommandType type,
            ObjectNode payload
    ) throws InterruptedException {
        return executor(type).execute(
                assignment(type, payload, Duration.ofMinutes(5))
        );
    }

    private WorkloadCommandExecutor executor(CommandType type) {
        return new WorkloadCommandExecutor(
                type,
                runtime,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static void assertSucceeded(
            String state,
            CommandExecutionOutcome outcome
    ) {
        assertEquals(
                JsonNodeFactory.instance.objectNode()
                        .put("state", state),
                outcome.result()
        );
    }

    private static WorkloadOutcome succeeded(WorkloadState state) {
        return new WorkloadOutcome.Succeeded(new WorkloadObservation(
                IDENTITY,
                state,
                "container-1",
                state == WorkloadState.EXITED ? 0 : null
        ));
    }

    private static AgentCommandAssignment assignment(
            CommandType type,
            ObjectNode payload,
            Duration remainingLease
    ) {
        return new AgentCommandAssignment(
                UUID.randomUUID(),
                UUID.randomUUID(),
                IDENTITY.nodeId(),
                1L,
                type,
                1,
                payload,
                1,
                3,
                "B".repeat(42) + "A",
                NOW,
                NOW.plus(remainingLease),
                NOW.plusSeconds(1200)
        );
    }

    private static ObjectNode targetPayload() {
        return JsonNodeFactory.instance.objectNode()
                .put("workloadId", IDENTITY.workloadId().toString())
                .put("generation", IDENTITY.generation());
    }

    private static ObjectNode startPayload() {

        ObjectNode payload = targetPayload()
                .put("image", "nginx:alpine");
        payload.putObject("limits")
                .put("cpuMillicores", 250)
                .put("memoryMib", 64);
        payload.putObject("port")
                .put("hostPort", 18080)
                .put("containerPort", 80);

        return payload;
    }
}
