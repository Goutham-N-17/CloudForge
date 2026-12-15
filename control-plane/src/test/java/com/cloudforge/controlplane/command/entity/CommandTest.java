package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T07:00:00.123456Z");

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final UUID IDEMPOTENCY_KEY =
            UUID.randomUUID();

    private ObjectNode validPayload() {

        return JsonNodeFactory.instance
                .objectNode()
                .put("message", "CloudForge test");
    }

    private Command create(
            JsonNode payload,
            int payloadVersion,
            int priority,
            int maxAttempts,
            Instant availableAt,
            Instant expiresAt,
            Instant createdAt
    ) {

        return Command.createPending(
                COMMAND_ID,
                NODE_ID,
                CommandType.NO_OP,
                payload,
                payloadVersion,
                IDEMPOTENCY_KEY,
                priority,
                maxAttempts,
                availableAt,
                expiresAt,
                createdAt
        );
    }

    private Command validCommand() {

        return create(
                validPayload(),
                1,
                0,
                3,
                NOW,
                NOW.plusSeconds(300),
                NOW
        );
    }

    // A. Initial state

    @Test
    void shouldCreatePendingCommand() {

        Command command = validCommand();

        assertAll(
                () -> assertEquals(
                        COMMAND_ID, command.getId()
                ),
                () -> assertEquals(
                        NODE_ID, command.getNodeId()
                ),
                () -> assertEquals(
                        IDEMPOTENCY_KEY,
                        command.getIdempotencyKey()
                ),
                () -> assertEquals(
                        CommandType.NO_OP,
                        command.getCommandType()
                ),
                () -> assertEquals(
                        CommandStatus.PENDING,
                        command.getStatus()
                ),
                () -> assertEquals(
                        0, command.getAttemptCount()
                ),
                () -> assertEquals(
                        3, command.getMaxAttempts()
                ),
                () -> assertEquals(
                        0, command.getVersion()
                ),
                () -> assertNull(
                        command.getCompletedAt()
                ),
                () -> assertEquals(
                        NOW, command.getUpdatedAt()
                ),
                () -> assertFalse(command.isTerminal()),
                () -> assertTrue(
                        command.hasRemainingAttempts()
                )
        );
    }

    // B. Payload validation

    @Test
    void shouldRejectNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        null, 1, 0, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    @Test
    void shouldRejectArrayPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        JsonNodeFactory.instance.arrayNode(),
                        1, 0, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    @Test
    void shouldRejectScalarPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        JsonNodeFactory.instance.textNode("invalid"),
                        1, 0, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    @Test
    void shouldRejectJsonNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        JsonNodeFactory.instance.nullNode(),
                        1, 0, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    // C. Defensive copying

    @Test
    void shouldDefensivelyCopyInputPayload() {

        ObjectNode payload = validPayload();

        Command command = create(
                payload, 1, 0, 3,
                NOW, NOW.plusSeconds(300), NOW
        );

        payload.put("message", "Modified");

        assertEquals(
                "CloudForge test",
                command.getPayload().get("message").asText()
        );
    }

    @Test
    void shouldDefensivelyCopyReturnedPayload() {

        Command command = validCommand();

        ObjectNode returned =
                (ObjectNode) command.getPayload();

        returned.put("message", "Modified");

        assertEquals(
                "CloudForge test",
                command.getPayload().get("message").asText()
        );
    }

    // D. Configuration boundaries

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 2})
    void shouldRejectUnsupportedPayloadVersion(
            int version
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), version, 0, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void shouldRejectInvalidPriority(int priority) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, priority, 3,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 11})
    void shouldRejectInvalidMaxAttempts(
            int maxAttempts
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, 0, maxAttempts,
                        NOW, NOW.plusSeconds(300), NOW
                )
        );
    }

    // E. Scheduling validation

    @Test
    void shouldRejectAvailabilityBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, 0, 3,
                        NOW.minusSeconds(1),
                        NOW.plusSeconds(300),
                        NOW
                )
        );
    }

    @Test
    void shouldRejectAvailabilityAtExpiration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, 0, 3,
                        NOW.plusSeconds(300),
                        NOW.plusSeconds(300),
                        NOW
                )
        );
    }

    @Test
    void shouldRejectExpirationAtCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, 0, 3,
                        NOW, NOW, NOW
                )
        );
    }

    // F. Timestamp precision

    @Test
    void shouldNormalizeTimestampsToMicroseconds() {

        Instant preciseTime = NOW.plusNanos(999);

        Command command = create(
                validPayload(), 1, 0, 3,
                preciseTime,
                preciseTime.plusSeconds(300),
                preciseTime
        );

        assertEquals(NOW, command.getCreatedAt());

        assertEquals(NOW, command.getAvailableAt());

        assertEquals(NOW, command.getUpdatedAt());

        assertEquals(
                NOW.plusSeconds(300),
                command.getExpiresAt()
        );
    }

    @Test
    void shouldRejectWindowCollapsedByNormalization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        validPayload(), 1, 0, 3,
                        NOW,
                        NOW.plusNanos(999),
                        NOW
                )
        );
    }

    // G. Claim eligibility boundaries

    @Test
    void shouldNotBeClaimableBeforeAvailability() {

        Command command = create(
                validPayload(), 1, 0, 3,
                NOW.plusSeconds(10),
                NOW.plusSeconds(300),
                NOW
        );

        assertFalse(command.isClaimableAt(NOW));
    }

    @Test
    void shouldBeClaimableAtExactAvailability() {

        assertTrue(
                validCommand().isClaimableAt(NOW)
        );
    }

    @Test
    void shouldBeClaimableOneMicrosecondBeforeExpiry() {

        assertTrue(
                validCommand().isClaimableAt(
                        NOW.plusSeconds(300).minusNanos(1000)
                )
        );
    }

    @Test
    void shouldNotBeClaimableAtExactExpiry() {

        Command command = validCommand();

        assertFalse(
                command.isClaimableAt(NOW.plusSeconds(300))
        );

        assertTrue(
                command.isExpiredAt(NOW.plusSeconds(300))
        );
    }

    @Test
    void shouldNotBeClaimableAfterExpiry() {

        assertFalse(
                validCommand().isClaimableAt(
                        NOW.plusSeconds(301)
                )
        );
    }

    // H. Workload commands

    @Test
    void shouldCreateCommandForWorkload() {

        UUID workloadId = UUID.randomUUID();

        Command command = workloadCommand(
                workloadId,
                CommandType.WORKLOAD_STOP
        );

        assertEquals(NODE_ID, command.getNodeId());
        assertEquals(workloadId, command.getWorkloadId());
        assertEquals(CommandStatus.PENDING, command.getStatus());
        assertEquals(NOW, command.getAvailableAt());
        assertEquals(
                NOW.plusSeconds(1200),
                command.getExpiresAt()
        );
        assertNull(validCommand().getWorkloadId());
    }

    @Test
    void shouldNameWorkloadOnlyInWorkloadCommands() {

        assertThrows(
                IllegalArgumentException.class,
                () -> workloadCommand(
                        null,
                        CommandType.WORKLOAD_START
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> workloadCommand(
                        UUID.randomUUID(),
                        CommandType.NO_OP
                )
        );
    }

    private static Command workloadCommand(
            UUID workloadId,
            CommandType type
    ) {
        return Command.createForWorkload(
                NODE_ID,
                workloadId,
                type,
                JsonNodeFactory.instance.objectNode(),
                IDEMPOTENCY_KEY,
                NOW
        );
    }
}
