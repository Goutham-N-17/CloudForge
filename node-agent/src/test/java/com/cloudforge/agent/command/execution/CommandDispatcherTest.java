package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.command.execution.executor.NoOpCommandExecutor;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class CommandDispatcherTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final String LEASE_TOKEN =
            "A".repeat(43);

    private static AgentCommandAssignment assignment(
            JsonNode payload
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                payload,
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    private static AgentCommandAssignment validAssignment() {

        return assignment(
                MAPPER.createObjectNode()
        );
    }

    private static CommandExecutionOutcome successfulOutcome() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.put("acknowledged", true);

        return CommandExecutionOutcome.succeeded(
                result
        );
    }

    private static CommandExecutionOutcome failedOutcome() {

        return CommandExecutionOutcome.failed(
                "EXECUTION_FAILED",
                "Command execution failed"
        );
    }

    // ========================================================
    // B. Observable test executor
    // ========================================================

    private static final class RecordingExecutor
            implements CommandExecutor {

        private CommandType commandType =
                CommandType.NO_OP;

        private CommandExecutionOutcome outcome =
                successfulOutcome();

        private RuntimeException runtimeFailure;

        private InterruptedException interruptionFailure;

        private boolean interruptDuringExecution;

        private boolean interruptDuringTypeLookup;

        private int executionCount;

        private AgentCommandAssignment lastAssignment;

        @Override
        public CommandType commandType() {

            if (interruptDuringTypeLookup) {

                Thread.currentThread().interrupt();
            }

            return commandType;
        }

        @Override
        public CommandExecutionOutcome execute(
                AgentCommandAssignment assignment
        ) throws InterruptedException {

            executionCount++;

            lastAssignment = assignment;

            if (interruptDuringExecution) {

                Thread.currentThread().interrupt();
            }

            if (interruptionFailure != null) {

                throw interruptionFailure;
            }

            if (runtimeFailure != null) {

                throw runtimeFailure;
            }

            return outcome;
        }
    }

    private static CommandDispatcher dispatcher(
            CommandExecutor executor
    ) {

        return new CommandDispatcher(
                List.of(executor)
        );
    }

    // ========================================================
    // C. Constructor validation
    // ========================================================

    @Test
    void shouldConstructDispatcherWithRegisteredExecutor() {

        RecordingExecutor executor =
                new RecordingExecutor();

        assertDoesNotThrow(
                () -> dispatcher(executor)
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldRejectNullExecutorCollection() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandDispatcher(null)
                );

        assertEquals(
                "Registered command executors are required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectEmptyExecutorCollection() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandDispatcher(List.of())
                );

        assertEquals(
                "At least one command executor is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectCollectionContainingNullExecutor() {

        List<CommandExecutor> executors =
                new ArrayList<>();

        executors.add(null);

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandDispatcher(executors)
                );

        assertEquals(
                "Command executor is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullExecutorAfterValidRegistration() {

        RecordingExecutor executor =
                new RecordingExecutor();

        Collection<CommandExecutor> executors =
                Arrays.asList(
                        executor,
                        null
                );

        assertThrows(
                NullPointerException.class,
                () -> new CommandDispatcher(executors)
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldRejectExecutorWithNullCommandType() {

        RecordingExecutor executor =
                new RecordingExecutor();

        executor.commandType = null;

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> dispatcher(executor)
                );

        assertEquals(
                "Executor command type is required",
                exception.getMessage()
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldRejectDuplicateCommandTypeRegistration() {

        RecordingExecutor first =
                new RecordingExecutor();

        RecordingExecutor second =
                new RecordingExecutor();

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandDispatcher(
                                List.of(first, second)
                        )
                );

        assertEquals(
                "Duplicate command executor registration: NO_OP",
                exception.getMessage()
        );

        assertEquals(0, first.executionCount);

        assertEquals(0, second.executionCount);
    }

    @Test
    void shouldRejectRepeatedRegistrationOfSameExecutor() {

        RecordingExecutor executor =
                new RecordingExecutor();

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandDispatcher(
                        List.of(executor, executor)
                )
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldRejectDuplicateRegistrationWithRealExecutors() {

        CommandPayloadValidator validator =
                new CommandPayloadValidator();

        CommandExecutor first =
                new NoOpCommandExecutor(validator);

        CommandExecutor second =
                new NoOpCommandExecutor(validator);

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandDispatcher(
                        List.of(first, second)
                )
        );
    }

    // ========================================================
    // D. Supported command inspection
    // ========================================================

    @Test
    void shouldSupportRegisteredCommandType() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        assertTrue(
                dispatcher.supports(CommandType.NO_OP)
        );
    }

    @Test
    void shouldNotSupportNullCommandType() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        assertFalse(
                dispatcher.supports(null)
        );
    }

    @Test
    void shouldReturnExactSupportedCommandTypes() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        assertEquals(
                Set.of(CommandType.NO_OP),
                dispatcher.supportedCommandTypes()
        );
    }

    @Test
    void shouldNotExecuteCommandsDuringRegistryInspection() {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        dispatcher.supports(CommandType.NO_OP);

        dispatcher.supports(null);

        dispatcher.supportedCommandTypes();

        assertEquals(0, executor.executionCount);

        assertNull(executor.lastAssignment);
    }

    // ========================================================
    // E. Registry immutability
    // ========================================================

    @Test
    void shouldPreserveRegistryAfterSourceCollectionIsCleared()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        List<CommandExecutor> executors =
                new ArrayList<>();

        executors.add(executor);

        CommandDispatcher dispatcher =
                new CommandDispatcher(executors);

        executors.clear();

        assertTrue(
                dispatcher.supports(CommandType.NO_OP)
        );

        assertSame(
                executor.outcome,
                dispatcher.dispatch(validAssignment())
        );

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldPreserveOriginalExecutorAfterCollectionReplacement()
            throws Exception {

        RecordingExecutor original =
                new RecordingExecutor();

        RecordingExecutor replacement =
                new RecordingExecutor();

        List<CommandExecutor> executors =
                new ArrayList<>();

        executors.add(original);

        CommandDispatcher dispatcher =
                new CommandDispatcher(executors);

        executors.set(0, replacement);

        dispatcher.dispatch(validAssignment());

        assertEquals(1, original.executionCount);

        assertEquals(0, replacement.executionCount);
    }

    @Test
    void shouldRejectRemovalFromSupportedCommandTypes() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        Set<CommandType> supported =
                dispatcher.supportedCommandTypes();

        assertThrows(
                UnsupportedOperationException.class,
                () -> supported.remove(CommandType.NO_OP)
        );

        assertTrue(
                dispatcher.supports(CommandType.NO_OP)
        );
    }

    @Test
    void shouldRejectClearingSupportedCommandTypes() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        assertThrows(
                UnsupportedOperationException.class,
                () -> dispatcher.supportedCommandTypes().clear()
        );

        assertEquals(
                Set.of(CommandType.NO_OP),
                dispatcher.supportedCommandTypes()
        );
    }

    @Test
    void shouldRejectIteratorBasedRegistryModification() {

        CommandDispatcher dispatcher =
                dispatcher(new RecordingExecutor());

        var iterator =
                dispatcher.supportedCommandTypes()
                        .iterator();

        assertEquals(
                CommandType.NO_OP,
                iterator.next()
        );

        assertThrows(
                UnsupportedOperationException.class,
                iterator::remove
        );

        assertTrue(
                dispatcher.supports(CommandType.NO_OP)
        );
    }

    // ========================================================
    // F. Successful dispatch
    // ========================================================

    @Test
    void shouldDispatchToRegisteredExecutor()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(validAssignment());

        assertNotNull(outcome);

        assertTrue(outcome.isSucceeded());

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldForwardOriginalAssignmentToExecutor()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        AgentCommandAssignment assignment =
                validAssignment();

        dispatcher.dispatch(assignment);

        assertSame(
                assignment,
                executor.lastAssignment
        );
    }

    @Test
    void shouldReturnOriginalSuccessfulOutcome()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandExecutionOutcome expected =
                successfulOutcome();

        executor.outcome = expected;

        CommandExecutionOutcome actual =
                dispatcher(executor)
                        .dispatch(validAssignment());

        assertSame(expected, actual);

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldReturnOriginalFailedOutcome()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandExecutionOutcome expected =
                failedOutcome();

        executor.outcome = expected;

        CommandExecutionOutcome actual =
                dispatcher(executor)
                        .dispatch(validAssignment());

        assertSame(expected, actual);

        assertTrue(actual.isFailed());

        assertEquals(1, executor.executionCount);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            5,
            10,
            25,
            50,
            100
    })
    void shouldInvokeExecutorExactlyOncePerDispatch(
            int dispatchCount
    ) throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        for (int index = 0;
                index < dispatchCount;
                index++) {

            dispatcher.dispatch(validAssignment());

            assertEquals(
                    index + 1,
                    executor.executionCount
            );
        }
    }

    @Test
    void shouldNotRetryFailedExecutionOutcome()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        executor.outcome = failedOutcome();

        CommandExecutionOutcome outcome =
                dispatcher(executor)
                        .dispatch(validAssignment());

        assertTrue(outcome.isFailed());

        assertEquals(1, executor.executionCount);
    }

    // ========================================================
    // G. Invalid dispatch arguments and outcomes
    // ========================================================

    @Test
    void shouldRejectNullAssignment() {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> dispatcher.dispatch(null)
                );

        assertEquals(
                "Command assignment is required",
                exception.getMessage()
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldRejectNullExecutionOutcome() {

        RecordingExecutor executor =
                new RecordingExecutor();

        executor.outcome = null;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertEquals(
                "Command executor returned no outcome",
                exception.getMessage()
        );

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldNotRetryExecutorAfterNullOutcome() {

        RecordingExecutor executor =
                new RecordingExecutor();

        executor.outcome = null;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        assertThrows(
                IllegalStateException.class,
                () -> dispatcher.dispatch(
                        validAssignment()
                )
        );

        assertEquals(1, executor.executionCount);
    }

    // ========================================================
    // H. Executor type stability
    // ========================================================

    @Test
    void shouldRejectExecutorWhoseCommandTypeChanges() {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        // NO_OP is currently the only enum constant.
        // Null simulates a violated registration contract.

        executor.commandType = null;

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertEquals(
                "Registered executor command type changed",
                exception.getMessage()
        );

        assertEquals(0, executor.executionCount);
    }

    @Test
    void shouldPreserveRegistryDespiteExecutorTypeViolation() {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        executor.commandType = null;

        assertTrue(
                dispatcher.supports(CommandType.NO_OP)
        );

        assertEquals(
                Set.of(CommandType.NO_OP),
                dispatcher.supportedCommandTypes()
        );

        assertThrows(
                IllegalStateException.class,
                () -> dispatcher.dispatch(
                        validAssignment()
                )
        );

        assertEquals(0, executor.executionCount);
    }

    // ========================================================
    // I. Unexpected exception propagation
    // ========================================================

    @Test
    void shouldPropagateOriginalRuntimeException() {

        RecordingExecutor executor =
                new RecordingExecutor();

        IllegalStateException expected =
                new IllegalStateException(
                        "Test executor failure"
                );

        executor.runtimeFailure = expected;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        IllegalStateException actual =
                assertThrows(
                        IllegalStateException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertSame(expected, actual);

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldPropagateIllegalArgumentExceptionFromExecutor() {

        RecordingExecutor executor =
                new RecordingExecutor();

        IllegalArgumentException expected =
                new IllegalArgumentException(
                        "Test argument failure"
                );

        executor.runtimeFailure = expected;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertSame(expected, actual);

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldPropagateNullPointerExceptionFromExecutor() {

        RecordingExecutor executor =
                new RecordingExecutor();

        NullPointerException expected =
                new NullPointerException(
                        "Test internal failure"
                );

        executor.runtimeFailure = expected;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        NullPointerException actual =
                assertThrows(
                        NullPointerException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertSame(expected, actual);

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldPropagateExecutorInterruptedException() {

        RecordingExecutor executor =
                new RecordingExecutor();

        InterruptedException expected =
                new InterruptedException(
                        "Test executor interruption"
                );

        executor.interruptionFailure = expected;

        CommandDispatcher dispatcher =
                dispatcher(executor);

        InterruptedException actual =
                assertThrows(
                        InterruptedException.class,
                        () -> dispatcher.dispatch(
                                validAssignment()
                        )
                );

        assertSame(expected, actual);

        assertEquals(1, executor.executionCount);
    }

    // ========================================================
    // J. Dedicated interruption test helper
    // ========================================================

    @FunctionalInterface
    private interface InterruptibleTest {

        void run() throws Exception;
    }

    private static void runOnDedicatedThread(
            InterruptibleTest test
    ) throws Exception {

        FutureTask<Void> task =
                new FutureTask<>(() -> {

                    try {

                        test.run();

                    } finally {

                        Thread.interrupted();
                    }

                    return null;
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("command-dispatcher-test")
                .unstarted(task);

        worker.start();

        try {

            task.get(
                    5,
                    TimeUnit.SECONDS
            );

        } finally {

            worker.interrupt();

            worker.join(5000);

            assertFalse(
                    worker.isAlive(),
                    "Dispatcher test worker did not terminate"
            );
        }
    }

    // ========================================================
    // K. Cooperative interruption handling
    // ========================================================

    @Test
    void shouldRejectPreInterruptedDispatch()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            Thread.currentThread().interrupt();

            InterruptedException exception =
                    assertThrows(
                            InterruptedException.class,
                            () -> dispatcher.dispatch(
                                    validAssignment()
                            )
                    );

            assertEquals(
                    "Command dispatch interrupted",
                    exception.getMessage()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(0, executor.executionCount);
        });
    }

    @Test
    void shouldRejectInterruptionBeforeExecutorInvocation()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            // Interrupt during commandType() inspection,
            // after dispatch's first interruption check.

            executor.interruptDuringTypeLookup = true;

            assertThrows(
                    InterruptedException.class,
                    () -> dispatcher.dispatch(
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(0, executor.executionCount);
        });
    }

    @Test
    void shouldPropagateInterruptionAfterSuccessfulExecution()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            executor.interruptDuringExecution = true;

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            InterruptedException exception =
                    assertThrows(
                            InterruptedException.class,
                            () -> dispatcher.dispatch(
                                    validAssignment()
                            )
                    );

            assertEquals(
                    "Command dispatch interrupted",
                    exception.getMessage()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(1, executor.executionCount);
        });
    }

    @Test
    void shouldPropagateInterruptionAfterFailedExecution()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            executor.outcome = failedOutcome();

            executor.interruptDuringExecution = true;

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            assertThrows(
                    InterruptedException.class,
                    () -> dispatcher.dispatch(
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(1, executor.executionCount);
        });
    }

    @Test
    void shouldPrioritizeInterruptionOverNullOutcome()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            executor.outcome = null;

            executor.interruptDuringExecution = true;

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            assertThrows(
                    InterruptedException.class,
                    () -> dispatcher.dispatch(
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(1, executor.executionCount);
        });
    }

    @Test
    void shouldPreserveInterruptFlagFromExecutorException()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            InterruptedException expected =
                    new InterruptedException(
                            "Test interruption"
                    );

            executor.interruptionFailure = expected;

            executor.interruptDuringExecution = true;

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            InterruptedException actual =
                    assertThrows(
                            InterruptedException.class,
                            () -> dispatcher.dispatch(
                                    validAssignment()
                            )
                    );

            assertSame(expected, actual);

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(1, executor.executionCount);
        });
    }

    @Test
    void shouldNotInterruptNormalDispatchThread()
            throws Exception {

        assertFalse(
                Thread.currentThread().isInterrupted()
        );

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        assertTrue(
                dispatcher.dispatch(validAssignment())
                        .isSucceeded()
        );

        assertFalse(
                Thread.currentThread().isInterrupted()
        );

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldAllowDispatchAfterInterruptFlagIsCleared()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingExecutor executor =
                    new RecordingExecutor();

            CommandDispatcher dispatcher =
                    dispatcher(executor);

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> dispatcher.dispatch(
                            validAssignment()
                    )
            );

            assertEquals(0, executor.executionCount);

            assertTrue(Thread.interrupted());

            assertFalse(
                    Thread.currentThread().isInterrupted()
            );

            assertTrue(
                    dispatcher.dispatch(validAssignment())
                            .isSucceeded()
            );

            assertEquals(1, executor.executionCount);
        });
    }

    // ========================================================
    // L. Independent dispatch operations
    // ========================================================

    @Test
    void shouldAllowSuccessfulDispatchAfterFailedOutcome()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        executor.outcome = failedOutcome();

        assertTrue(
                dispatcher.dispatch(validAssignment())
                        .isFailed()
        );

        executor.outcome = successfulOutcome();

        assertTrue(
                dispatcher.dispatch(validAssignment())
                        .isSucceeded()
        );

        assertEquals(2, executor.executionCount);
    }

    @Test
    void shouldAllowExplicitDispatchAfterRuntimeException()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        executor.runtimeFailure =
                new IllegalStateException(
                        "Test executor failure"
                );

        assertThrows(
                IllegalStateException.class,
                () -> dispatcher.dispatch(
                        validAssignment()
                )
        );

        assertEquals(1, executor.executionCount);

        executor.runtimeFailure = null;

        assertTrue(
                dispatcher.dispatch(validAssignment())
                        .isSucceeded()
        );

        assertEquals(2, executor.executionCount);
    }

    @Test
    void shouldAllowExplicitDispatchAfterNullOutcome()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        executor.outcome = null;

        assertThrows(
                IllegalStateException.class,
                () -> dispatcher.dispatch(
                        validAssignment()
                )
        );

        executor.outcome = successfulOutcome();

        assertTrue(
                dispatcher.dispatch(validAssignment())
                        .isSucceeded()
        );

        assertEquals(2, executor.executionCount);
    }

    @Test
    void shouldForwardEachAssignmentIndependently()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        AgentCommandAssignment first =
                validAssignment();

        AgentCommandAssignment second =
                assignment(
                        MAPPER.createObjectNode()
                                .put("message", "Second assignment")
                );

        dispatcher.dispatch(first);

        assertSame(
                first,
                executor.lastAssignment
        );

        dispatcher.dispatch(second);

        assertSame(
                second,
                executor.lastAssignment
        );

        assertEquals(2, executor.executionCount);
    }

    @Test
    void shouldKeepIndependentDispatcherRegistries()
            throws Exception {

        RecordingExecutor first =
                new RecordingExecutor();

        RecordingExecutor second =
                new RecordingExecutor();

        CommandDispatcher firstDispatcher =
                dispatcher(first);

        CommandDispatcher secondDispatcher =
                dispatcher(second);

        firstDispatcher.dispatch(validAssignment());

        assertEquals(1, first.executionCount);

        assertEquals(0, second.executionCount);

        secondDispatcher.dispatch(validAssignment());

        assertEquals(1, first.executionCount);

        assertEquals(1, second.executionCount);
    }

    // ========================================================
    // M. Real NO_OP executor integration
    // ========================================================

    @Test
    void shouldDispatchRealNoOpExecutor()
            throws Exception {

        NoOpCommandExecutor executor =
                new NoOpCommandExecutor(
                        new CommandPayloadValidator()
                );

        CommandDispatcher dispatcher =
                dispatcher(executor);

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(validAssignment());

        assertTrue(outcome.isSucceeded());

        assertEquals(
                MAPPER.createObjectNode()
                        .put("acknowledged", true),
                outcome.result()
        );

        assertNull(outcome.errorCode());

        assertNull(outcome.errorMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CloudForge",
            "Hello World",
            "echo CloudForge",
            "docker ps",
            "\u4E2D\u6587",
            "\uD83D\uDE00"
    })
    void shouldDispatchRealExecutorWithValidMessage(
            String message
    ) throws Exception {

        CommandDispatcher dispatcher =
                dispatcher(
                        new NoOpCommandExecutor(
                                new CommandPayloadValidator()
                        )
                );

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                                .put("message", message)
                );

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(assignment);

        assertTrue(outcome.isSucceeded());

        assertEquals(
                MAPPER.createObjectNode()
                        .put("acknowledged", true),
                outcome.result()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "\t",
            "\n",
            "Invalid\nMessage"
    })
    void shouldReturnRealExecutorPayloadFailure(
            String message
    ) throws Exception {

        CommandDispatcher dispatcher =
                dispatcher(
                        new NoOpCommandExecutor(
                                new CommandPayloadValidator()
                        )
                );

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                                .put("message", message)
                );

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(assignment);

        assertTrue(outcome.isFailed());

        assertEquals(
                "INVALID_PAYLOAD",
                outcome.errorCode()
        );

        assertEquals(
                "Command payload rejected",
                outcome.errorMessage()
        );

        assertNull(outcome.result());
    }

    @Test
    void shouldReturnRealExecutorFailureForUnknownField()
            throws Exception {

        CommandDispatcher dispatcher =
                dispatcher(
                        new NoOpCommandExecutor(
                                new CommandPayloadValidator()
                        )
                );

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                                .put("unexpected", true)
                );

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(assignment);

        assertTrue(outcome.isFailed());

        assertEquals(
                "INVALID_PAYLOAD",
                outcome.errorCode()
        );
    }

    @Test
    void shouldNotExposeSensitivePayloadInRealExecutorFailure()
            throws Exception {

        CommandDispatcher dispatcher =
                dispatcher(
                        new NoOpCommandExecutor(
                                new CommandPayloadValidator()
                        )
                );

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                                .put(
                                        "CONFIDENTIAL_FIELD",
                                        "CONFIDENTIAL_VALUE"
                                )
                );

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(assignment);

        assertTrue(outcome.isFailed());

        String diagnostic =
                outcome.toString()
                        + outcome.errorMessage()
                        + outcome.errorCode();

        assertFalse(
                diagnostic.contains("CONFIDENTIAL_FIELD")
        );

        assertFalse(
                diagnostic.contains("CONFIDENTIAL_VALUE")
        );

        assertFalse(
                diagnostic.contains(LEASE_TOKEN)
        );
    }

    // ========================================================
    // N. Responsibility boundaries
    // ========================================================

    @Test
    void shouldKeepDispatcherIndependentOfTemporalEligibility()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        AgentCommandAssignment assignment =
                validAssignment();

        assertTrue(
                assignment.isLeaseExpiredAt(
                        CLAIMED_AT.plusSeconds(31)
                )
        );

        // Direct dispatch deliberately bypasses eligibility.
        // Production orchestration must perform that check.

        assertTrue(
                dispatcher.dispatch(assignment)
                        .isSucceeded()
        );

        assertEquals(1, executor.executionCount);
    }

    @Test
    void shouldNotPerformCommandSpecificValidationItself()
            throws Exception {

        RecordingExecutor executor =
                new RecordingExecutor();

        CommandDispatcher dispatcher =
                dispatcher(executor);

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                                .put("unexpected", true)
                );

        // The selected executor is responsible for
        // command-specific payload validation.

        assertTrue(
                dispatcher.dispatch(assignment)
                        .isSucceeded()
        );

        assertSame(
                assignment,
                executor.lastAssignment
        );

        assertEquals(1, executor.executionCount);
    }
}