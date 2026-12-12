package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.command.execution.executor.NoOpCommandExecutor;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.agent.json.CommandAssignmentReader;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.List;
import java.util.UUID;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandExecutionPipelineIntegrationTest {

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

    private static final UUID OTHER_NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440003"
            );

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final Duration DEFAULT_MARGIN =
            Duration.ofSeconds(2);

    private static AgentIdentity identity(
            UUID nodeId,
            long registrationEpoch
    ) {

        return new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                URI.create("http://127.0.0.1:8080"),
                nodeId,
                "pipeline-test-node",
                registrationEpoch,
                CREDENTIAL,
                10,
                CLAIMED_AT.minusSeconds(60)
        );
    }

    private static AgentIdentity validIdentity() {

        return identity(NODE_ID, 1L);
    }

    private static ObjectNode emptyPayload() {

        return MAPPER.createObjectNode();
    }

    private static ObjectNode messagePayload(
            String message
    ) {

        return MAPPER.createObjectNode()
                .put("message", message);
    }

    // ========================================================
    // B. Simulated Control Plane assignment response
    // ========================================================

    private static ObjectNode assignmentResponse(
            JsonNode payload
    ) {

        ObjectNode response =
                MAPPER.createObjectNode();

        response.put(
                "commandId",
                COMMAND_ID.toString()
        );

        response.put(
                "attemptId",
                ATTEMPT_ID.toString()
        );

        response.put(
                "nodeId",
                NODE_ID.toString()
        );

        response.put(
                "registrationEpoch",
                1L
        );

        response.put(
                "commandType",
                CommandType.NO_OP.name()
        );

        response.put(
                "payloadVersion",
                CommandLimits.PAYLOAD_VERSION_1
        );

        response.set(
                "payload",
                payload
        );

        response.put(
                "attemptNumber",
                1
        );

        response.put(
                "maxAttempts",
                3
        );

        response.put(
                "leaseToken",
                LEASE_TOKEN
        );

        response.put(
                "claimedAt",
                CLAIMED_AT.toString()
        );

        response.put(
                "leaseExpiresAt",
                LEASE_EXPIRES_AT.toString()
        );

        response.put(
                "commandExpiresAt",
                COMMAND_EXPIRES_AT.toString()
        );

        return response;
    }

    private static String validResponseJson() {

        return assignmentResponse(
                emptyPayload()
        ).toString();
    }

    // ========================================================
    // C. Instrumented real executor
    // ========================================================

    private static final class CountingExecutor
            implements CommandExecutor {

        private final CommandExecutor delegate =
                new NoOpCommandExecutor(
                        new CommandPayloadValidator()
                );

        private final AtomicInteger invocationCount =
                new AtomicInteger();

        private AgentCommandAssignment lastAssignment;

        @Override
        public CommandType commandType() {

            return delegate.commandType();
        }

        @Override
        public CommandExecutionOutcome execute(
                AgentCommandAssignment assignment
        ) throws InterruptedException {

            invocationCount.incrementAndGet();

            lastAssignment = assignment;

            return delegate.execute(assignment);
        }

        private int invocationCount() {

            return invocationCount.get();
        }
    }

    // ========================================================
    // D. Test-only execution pipeline
    // ========================================================

    private static final class ExecutionPipeline {

        private final CommandAssignmentReader reader =
                new CommandAssignmentReader();

        private final CountingExecutor executor =
                new CountingExecutor();

        private final CommandDispatcher dispatcher =
                new CommandDispatcher(
                        List.of(executor)
                );

        private final CommandExecutionEligibility eligibility;

        private ExecutionPipeline(Instant timestamp) {

            this(
                    timestamp,
                    DEFAULT_MARGIN
            );
        }

        private ExecutionPipeline(
                Instant timestamp,
                Duration minimumRemainingLease
        ) {

            eligibility =
                    new CommandExecutionEligibility(
                            Clock.fixed(
                                    timestamp,
                                    ZoneOffset.UTC
                            ),
                            minimumRemainingLease
                    );
        }

        private CommandExecutionOutcome execute(
                AgentIdentity identity,
                String responseJson
        ) throws IOException,
                 CommandExecutionIneligibilityException,
                 InterruptedException {

            AgentCommandAssignment assignment =
                    reader.read(responseJson);

            eligibility.validate(
                    identity,
                    assignment
            );

            return dispatcher.dispatch(
                    assignment
            );
        }

        private int invocationCount() {

            return executor.invocationCount();
        }
    }

    // ========================================================
    // E. Reusable assertions
    // ========================================================

    private static void assertSuccessfulOutcome(
            CommandExecutionOutcome outcome
    ) {

        assertNotNull(outcome);

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                outcome.status()
        );

        assertTrue(outcome.isSucceeded());

        assertFalse(outcome.isFailed());

        assertEquals(
                MAPPER.createObjectNode()
                        .put("acknowledged", true),
                outcome.result()
        );

        assertNull(outcome.errorCode());

        assertNull(outcome.errorMessage());
    }

    private static void assertInvalidPayloadOutcome(
            CommandExecutionOutcome outcome
    ) {

        assertNotNull(outcome);

        assertEquals(
                CommandAttemptStatus.FAILED,
                outcome.status()
        );

        assertTrue(outcome.isFailed());

        assertFalse(outcome.isSucceeded());

        assertNull(outcome.result());

        assertEquals(
                "INVALID_PAYLOAD",
                outcome.errorCode()
        );

        assertEquals(
                "Command payload rejected",
                outcome.errorMessage()
        );
    }

    private static void assertEligibilityRejected(
            ExecutionPipeline pipeline,
            AgentIdentity identity,
            String responseJson,
            CommandExecutionIneligibilityReason reason
    ) {

        int previousInvocationCount =
                pipeline.invocationCount();

        CommandExecutionIneligibilityException exception =
                assertThrows(
                        CommandExecutionIneligibilityException.class,
                        () -> pipeline.execute(
                                identity,
                                responseJson
                        )
                );

        assertSame(
                reason,
                exception.reason()
        );

        assertEquals(
                "Command execution rejected: "
                        + reason.name(),
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertEquals(
                previousInvocationCount,
                pipeline.invocationCount()
        );
    }

    private static void assertReaderRejected(
            ExecutionPipeline pipeline,
            String responseJson
    ) {

        int previousInvocationCount =
                pipeline.invocationCount();

        IOException exception =
                assertThrows(
                        IOException.class,
                        () -> pipeline.execute(
                                validIdentity(),
                                responseJson
                        )
                );

        assertEquals(
                "Invalid command assignment response JSON",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertEquals(
                previousInvocationCount,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // F. Successful end-to-end local execution
    // ========================================================

    @Test
    void shouldExecuteValidEmptyPayload()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome outcome =
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                );

        assertSuccessfulOutcome(outcome);

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "A",
            "CloudForge",
            "Hello CloudForge",
            " Leading whitespace",
            "Trailing whitespace ",
            " Both sides ",
            "echo CloudForge",
            "docker ps",
            "SELECT 1",
            "caf\u00E9",
            "\u4E2D\u6587",
            "\uD83D\uDE00",
            "CloudForge \uD83D\uDE80",
            "{\"example\":true}"
    })
    void shouldExecuteValidMessageThroughPipeline(
            String message
    ) throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(
                        CLAIMED_AT.plusSeconds(5)
                );

        String responseJson =
                assignmentResponse(
                        messagePayload(message)
                ).toString();

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        responseJson
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );

        assertEquals(
                message,
                pipeline.executor.lastAssignment
                        .payload()
                        .get("message")
                        .textValue()
        );
    }

    @Test
    void shouldExecuteMaximumLengthMessage()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        String message =
                "A".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload(message)
                        ).toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldExecuteMaximumLengthMultibyteMessage()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        String message =
                "\u4E2D".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload(message)
                        ).toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // G. Assignment metadata preservation
    // ========================================================

    @Test
    void shouldPreserveAssignmentMetadataThroughPipeline()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        pipeline.execute(
                validIdentity(),
                validResponseJson()
        );

        AgentCommandAssignment received =
                pipeline.executor.lastAssignment;

        assertNotNull(received);

        assertEquals(
                COMMAND_ID,
                received.commandId()
        );

        assertEquals(
                ATTEMPT_ID,
                received.attemptId()
        );

        assertEquals(
                NODE_ID,
                received.nodeId()
        );

        assertEquals(
                1L,
                received.registrationEpoch()
        );

        assertEquals(
                CommandType.NO_OP,
                received.commandType()
        );

        assertEquals(
                CommandLimits.PAYLOAD_VERSION_1,
                received.payloadVersion()
        );

        assertEquals(
                emptyPayload(),
                received.payload()
        );

        assertEquals(
                1,
                received.attemptNumber()
        );

        assertEquals(
                3,
                received.maxAttempts()
        );

        assertEquals(
                LEASE_TOKEN,
                received.leaseToken()
        );

        assertEquals(
                CLAIMED_AT,
                received.claimedAt()
        );

        assertEquals(
                LEASE_EXPIRES_AT,
                received.leaseExpiresAt()
        );

        assertEquals(
                COMMAND_EXPIRES_AT,
                received.commandExpiresAt()
        );
    }

    // ========================================================
    // H. Invalid payload semantics
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "\r",
            "Invalid\nMessage",
            "Invalid\tMessage",
            "\u2003",
            "\u3000"
    })
    void shouldReturnFailedOutcomeForInvalidMessage(
            String message
    ) throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome outcome =
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload(message)
                        ).toString()
                );

        assertInvalidPayloadOutcome(outcome);

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    private static Stream<JsonNode> invalidMessageValues() {

        return Stream.of(

                MAPPER.getNodeFactory().nullNode(),

                MAPPER.getNodeFactory().numberNode(100),

                MAPPER.getNodeFactory().numberNode(1.5),

                MAPPER.getNodeFactory().booleanNode(true),

                MAPPER.getNodeFactory().booleanNode(false),

                MAPPER.createArrayNode(),

                MAPPER.createArrayNode()
                        .add("example"),

                MAPPER.createObjectNode(),

                MAPPER.createObjectNode()
                        .put("text", "example")
        );
    }

    @ParameterizedTest
    @MethodSource("invalidMessageValues")
    void shouldReturnFailureForNonTextualMessage(
            JsonNode message
    ) throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.set("message", message);

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertInvalidPayloadOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(payload)
                                .toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "action",
            "script",
            "command",
            "Message",
            "credential",
            "leaseToken",
            "unexpected"
    })
    void shouldReturnFailureForUnknownPayloadField(
            String fieldName
    ) throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode()
                        .put(fieldName, "example");

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertInvalidPayloadOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(payload)
                                .toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldReturnFailureForOversizedMessage()
            throws Exception {

        String message =
                "A".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH + 1
                );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertInvalidPayloadOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload(message)
                        ).toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldReturnFailureForAdditionalPayloadField()
            throws Exception {

        ObjectNode payload =
                messagePayload("Valid message");

        payload.put("unexpected", true);

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertInvalidPayloadOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(payload)
                                .toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // I. Invalid assignment response JSON
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "{",
            "}",
            "[]",
            "null",
            "true",
            "123",
            "\"assignment\"",
            "{}",
            "{\"commandId\":}",
            "{\"commandId\":null}"
    })
    void shouldRejectInvalidAssignmentResponse(
            String responseJson
    ) {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                responseJson
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );

        assertNull(
                pipeline.executor.lastAssignment
        );
    }

    @Test
    void shouldRejectNullAssignmentResponse() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                null
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "commandId",
            "attemptId",
            "nodeId",
            "registrationEpoch",
            "commandType",
            "payloadVersion",
            "payload",
            "attemptNumber",
            "maxAttempts",
            "leaseToken",
            "claimedAt",
            "leaseExpiresAt",
            "commandExpiresAt"
    })
    void shouldRejectMissingAssignmentField(
            String fieldName
    ) {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.remove(fieldName);

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                response.toString()
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "commandId",
            "attemptId",
            "nodeId",
            "registrationEpoch",
            "commandType",
            "payloadVersion",
            "payload",
            "attemptNumber",
            "maxAttempts",
            "leaseToken",
            "claimedAt",
            "leaseExpiresAt",
            "commandExpiresAt"
    })
    void shouldRejectNullAssignmentField(
            String fieldName
    ) {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.putNull(fieldName);

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                response.toString()
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectUnknownAssignmentField() {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "unexpected",
                "CONFIDENTIAL_VALUE"
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                response.toString()
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectDuplicateAssignmentField() {

        String validJson =
                validResponseJson();

        String duplicateJson =
                validJson.substring(
                        0,
                        validJson.length() - 1
                )

                + ",\"registrationEpoch\":1}";

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                duplicateJson
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectTrailingJsonContent() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                validResponseJson() + "{}"
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // J. Unsupported command types and versions
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "no_op",
            "No_Op",
            "NO_OP ",
            " NO_OP",
            "UNKNOWN",
            "EXECUTE",
            "RUN_SHELL",
            "DEPLOY_CONTAINER"
    })
    void shouldRejectUnsupportedCommandType(
            String commandType
    ) {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "commandType",
                commandType
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                response.toString()
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            2,
            3,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedPayloadVersion(
            int payloadVersion
    ) {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "payloadVersion",
                payloadVersion
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                response.toString()
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // K. Assignment identity protection
    // ========================================================

    @Test
    void shouldBlockAssignmentForDifferentNode() {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "nodeId",
                OTHER_NODE_ID.toString()
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                response.toString(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );

        assertNull(
                pipeline.executor.lastAssignment
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            2L,
            3L,
            100L,
            Long.MAX_VALUE
    })
    void shouldBlockMismatchedRegistrationEpoch(
            long registrationEpoch
    ) {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "registrationEpoch",
                registrationEpoch
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                response.toString(),
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldExecuteMatchingNonDefaultRegistrationEpoch()
            throws Exception {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "registrationEpoch",
                10L
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertSuccessfulOutcome(
                pipeline.execute(
                        identity(NODE_ID, 10L),
                        response.toString()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // L. Temporal execution protection
    // ========================================================

    private static Stream<Arguments> rejectedTimestamps() {

        return Stream.of(

                Arguments.of(
                        CLAIMED_AT.minusNanos(1),
                        CommandExecutionIneligibilityReason
                                .CLAIM_TIMESTAMP_IN_FUTURE
                ),

                Arguments.of(
                        CLAIMED_AT.minusSeconds(1),
                        CommandExecutionIneligibilityReason
                                .CLAIM_TIMESTAMP_IN_FUTURE
                ),

                Arguments.of(
                        CLAIMED_AT.plusSeconds(28)
                                .plusNanos(1),
                        CommandExecutionIneligibilityReason
                                .INSUFFICIENT_LEASE_TIME
                ),

                Arguments.of(
                        CLAIMED_AT.plusSeconds(29),
                        CommandExecutionIneligibilityReason
                                .INSUFFICIENT_LEASE_TIME
                ),

                Arguments.of(
                        LEASE_EXPIRES_AT.minusNanos(1),
                        CommandExecutionIneligibilityReason
                                .INSUFFICIENT_LEASE_TIME
                ),

                Arguments.of(
                        LEASE_EXPIRES_AT,
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                ),

                Arguments.of(
                        LEASE_EXPIRES_AT.plusNanos(1),
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                ),

                Arguments.of(
                        COMMAND_EXPIRES_AT.minusNanos(1),
                        CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED
                ),

                Arguments.of(
                        COMMAND_EXPIRES_AT,
                        CommandExecutionIneligibilityReason
                                .COMMAND_EXPIRED
                ),

                Arguments.of(
                        COMMAND_EXPIRES_AT.plusNanos(1),
                        CommandExecutionIneligibilityReason
                                .COMMAND_EXPIRED
                )
        );
    }

    @ParameterizedTest
    @MethodSource("rejectedTimestamps")
    void shouldBlockTemporallyIneligibleAssignment(
            Instant timestamp,
            CommandExecutionIneligibilityReason reason
    ) {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(timestamp);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                validResponseJson(),
                reason
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    private static Stream<Instant> eligibleTimestamps() {

        return Stream.of(

                CLAIMED_AT,

                CLAIMED_AT.plusNanos(1),

                CLAIMED_AT.plusSeconds(1),

                CLAIMED_AT.plusSeconds(10),

                CLAIMED_AT.plusSeconds(20),

                CLAIMED_AT.plusSeconds(27),

                CLAIMED_AT.plusSeconds(28)
                        .minusNanos(1),

                CLAIMED_AT.plusSeconds(28)
        );
    }

    @ParameterizedTest
    @MethodSource("eligibleTimestamps")
    void shouldExecuteWithinEligibleTimeWindow(
            Instant timestamp
    ) throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(timestamp);

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectLeaseShorterThanMinimumMargin() {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "leaseExpiresAt",
                CLAIMED_AT.plusSeconds(1)
                        .toString()
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                response.toString(),
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldExecuteAtExactCustomSafetyMargin()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(
                        CLAIMED_AT.plusSeconds(25),
                        Duration.ofSeconds(5)
                );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectBelowCustomSafetyMargin() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(
                        CLAIMED_AT.plusSeconds(25)
                                .plusNanos(1),
                        Duration.ofSeconds(5)
                );

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                validResponseJson(),
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // M. Validation precedence across components
    // ========================================================

    @Test
    void shouldRejectMalformedResponseBeforeEligibility() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(COMMAND_EXPIRES_AT);

        assertReaderRejected(
                pipeline,
                "{"
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectIdentityBeforeInvalidPayloadExecution() {

        ObjectNode response =
                assignmentResponse(
                        messagePayload("")
                );

        response.put(
                "nodeId",
                OTHER_NODE_ID.toString()
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                response.toString(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectExpiredLeaseBeforeInvalidPayloadExecution() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(LEASE_EXPIRES_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                assignmentResponse(
                        messagePayload("")
                ).toString(),
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldRejectExpiredCommandBeforeInvalidPayloadExecution() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(COMMAND_EXPIRES_AT);

        assertEligibilityRejected(
                pipeline,
                validIdentity(),
                assignmentResponse(
                        messagePayload("")
                ).toString(),
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // N. Cooperative interruption
    // ========================================================

    @Test
    void shouldBlockPreInterruptedExecutionPipeline()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        AgentIdentity identity =
                validIdentity();

        String responseJson =
                validResponseJson();

        FutureTask<Void> task =
                new FutureTask<>(() -> {

                    Thread.currentThread().interrupt();

                    try {

                        assertThrows(
                                InterruptedException.class,
                                () -> pipeline.execute(
                                        identity,
                                        responseJson
                                )
                        );

                        assertTrue(
                                Thread.currentThread()
                                        .isInterrupted()
                        );

                        assertEquals(
                                0,
                                pipeline.invocationCount()
                        );

                    } finally {

                        Thread.interrupted();
                    }

                    return null;
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("execution-pipeline-interruption-test")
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
                    "Pipeline test worker did not terminate"
            );
        }

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // O. Diagnostic security
    // ========================================================

    @Test
    void shouldNotEchoSensitiveAssignmentDataInSuccess()
            throws Exception {

        String sensitiveMessage =
                "CONFIDENTIAL_COMMAND_MESSAGE";

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome outcome =
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload(
                                        sensitiveMessage
                                )
                        ).toString()
                );

        assertSuccessfulOutcome(outcome);

        String diagnostics =
                outcome.toString()
                        + outcome.result().toString();

        assertFalse(
                diagnostics.contains(sensitiveMessage)
        );

        assertFalse(
                diagnostics.contains(CREDENTIAL)
        );

        assertFalse(
                diagnostics.contains(LEASE_TOKEN)
        );
    }

    @Test
    void shouldNotExposeSensitiveInvalidPayload()
            throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode()
                        .put(
                                "CONFIDENTIAL_FIELD",
                                "CONFIDENTIAL_VALUE"
                        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome outcome =
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(payload)
                                .toString()
                );

        assertInvalidPayloadOutcome(outcome);

        String diagnostics =
                outcome.toString()
                        + outcome.errorCode()
                        + outcome.errorMessage();

        assertFalse(
                diagnostics.contains("CONFIDENTIAL_FIELD")
        );

        assertFalse(
                diagnostics.contains("CONFIDENTIAL_VALUE")
        );

        assertFalse(
                diagnostics.contains(CREDENTIAL)
        );

        assertFalse(
                diagnostics.contains(LEASE_TOKEN)
        );
    }

    @Test
    void shouldSanitizeMalformedResponseException() {

        ObjectNode response =
                assignmentResponse(
                        emptyPayload()
                );

        response.put(
                "commandType",
                "CONFIDENTIAL_COMMAND_TYPE"
        );

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        IOException exception =
                assertThrows(
                        IOException.class,
                        () -> pipeline.execute(
                                validIdentity(),
                                response.toString()
                        )
                );

        String diagnostics =
                exception.toString();

        assertFalse(
                diagnostics.contains(
                        "CONFIDENTIAL_COMMAND_TYPE"
                )
        );

        assertFalse(
                diagnostics.contains(LEASE_TOKEN)
        );

        assertNull(exception.getCause());

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldSanitizeEligibilityRejection() {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(LEASE_EXPIRES_AT);

        CommandExecutionIneligibilityException exception =
                assertThrows(
                        CommandExecutionIneligibilityException.class,
                        () -> pipeline.execute(
                                validIdentity(),
                                validResponseJson()
                        )
                );

        String diagnostics =
                exception.toString();

        assertFalse(
                diagnostics.contains(CREDENTIAL)
        );

        assertFalse(
                diagnostics.contains(LEASE_TOKEN)
        );

        assertFalse(
                diagnostics.contains(COMMAND_ID.toString())
        );

        assertFalse(
                diagnostics.contains(ATTEMPT_ID.toString())
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );
    }

    // ========================================================
    // P. Independent pipeline invocations
    // ========================================================

    @Test
    void shouldSucceedAfterReaderRejection()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertReaderRejected(
                pipeline,
                "{"
        );

        assertEquals(
                0,
                pipeline.invocationCount()
        );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldSucceedAfterIdentityRejection()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertEligibilityRejected(
                pipeline,
                identity(OTHER_NODE_ID, 1L),
                validResponseJson(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                )
        );

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldSucceedAfterInvalidPayloadOutcome()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        assertInvalidPayloadOutcome(
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload("")
                        ).toString()
                )
        );

        assertSuccessfulOutcome(
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                )
        );

        assertEquals(
                2,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldNotAutomaticallyRetryFailedExecution()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome outcome =
                pipeline.execute(
                        validIdentity(),
                        assignmentResponse(
                                messagePayload("")
                        ).toString()
                );

        assertInvalidPayloadOutcome(outcome);

        assertEquals(
                1,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldExecuteExactlyOncePerExplicitPipelineInvocation()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        for (int index = 0;
                index < 50;
                index++) {

            ObjectNode response =
                    assignmentResponse(
                            messagePayload(
                                    "Message " + index
                            )
                    );

            response.put(
                    "commandId",
                    UUID.randomUUID().toString()
            );

            response.put(
                    "attemptId",
                    UUID.randomUUID().toString()
            );

            assertSuccessfulOutcome(
                    pipeline.execute(
                            validIdentity(),
                            response.toString()
                    )
            );

            assertEquals(
                    index + 1,
                    pipeline.invocationCount()
            );
        }
    }

    @Test
    void shouldProtectOutcomeAcrossPipelineInvocations()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        CommandExecutionOutcome first =
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                );

        ObjectNode externalResult =
                (ObjectNode) first.result();

        externalResult.put(
                "acknowledged",
                false
        );

        externalResult.put(
                "unexpected",
                true
        );

        CommandExecutionOutcome second =
                pipeline.execute(
                        validIdentity(),
                        validResponseJson()
                );

        assertNotSame(
                first,
                second
        );

        assertSuccessfulOutcome(first);

        assertSuccessfulOutcome(second);

        assertEquals(
                first,
                second
        );

        assertEquals(
                2,
                pipeline.invocationCount()
        );
    }

    @Test
    void shouldIndependentlyHandleMixedPipelineOperations()
            throws Exception {

        ExecutionPipeline pipeline =
                new ExecutionPipeline(CLAIMED_AT);

        for (int index = 0;
                index < 25;
                index++) {

            assertReaderRejected(
                    pipeline,
                    "{"
            );

            assertEligibilityRejected(
                    pipeline,
                    identity(OTHER_NODE_ID, 1L),
                    validResponseJson(),
                    CommandExecutionIneligibilityReason
                            .NODE_ID_MISMATCH
            );

            assertInvalidPayloadOutcome(
                    pipeline.execute(
                            validIdentity(),
                            assignmentResponse(
                                    messagePayload("")
                            ).toString()
                    )
            );

            assertSuccessfulOutcome(
                    pipeline.execute(
                            validIdentity(),
                            validResponseJson()
                    )
            );
        }

        assertEquals(
                50,
                pipeline.invocationCount()
        );
    }
}