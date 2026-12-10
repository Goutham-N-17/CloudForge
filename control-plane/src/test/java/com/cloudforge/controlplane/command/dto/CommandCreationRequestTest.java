package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandCreationRequestTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID KEY =
            UUID.randomUUID();

    private ObjectNode payload() {

        return MAPPER.createObjectNode()
                .put("message", "Creation request test");
    }

    private CommandCreationRequest create(
            UUID nodeId,
            CommandType commandType,
            JsonNode payload,
            int payloadVersion,
            UUID key,
            int priority,
            int maxAttempts,
            Duration delay,
            Duration validity
    ) {

        return new CommandCreationRequest(
                nodeId,
                commandType,
                payload,
                payloadVersion,
                key,
                priority,
                maxAttempts,
                delay,
                validity
        );
    }

    private CommandCreationRequest createWithScheduling(
            Duration delay,
            Duration validity
    ) {

        return create(
                NODE_ID,
                CommandType.NO_OP,
                payload(),
                1,
                KEY,
                0,
                3,
                delay,
                validity
        );
    }

    // ========================================================
    // A. Request construction
    // ========================================================

    @Test
    void shouldCreateRequestUsingDefaults() {

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        KEY
                );

        assertEquals(NODE_ID, request.nodeId());

        assertEquals(
                CommandType.NO_OP,
                request.commandType()
        );

        assertEquals(KEY, request.idempotencyKey());

        assertEquals(
                CommandLimits.PAYLOAD_VERSION_1,
                request.payloadVersion()
        );

        assertEquals(
                CommandLimits.DEFAULT_PRIORITY,
                request.priority()
        );

        assertEquals(
                CommandLimits.DEFAULT_MAX_ATTEMPTS,
                request.maxAttempts()
        );

        assertEquals(
                Duration.ZERO,
                request.initialDelay()
        );

        assertEquals(
                Duration.ofMinutes(5),
                request.validityDuration()
        );
    }

    @Test
    void shouldCreateRequestWithCustomConfiguration() {

        CommandCreationRequest request = create(
                NODE_ID,
                CommandType.NO_OP,
                payload(),
                1,
                KEY,
                75,
                8,
                Duration.ofSeconds(30),
                Duration.ofMinutes(10)
        );

        assertEquals(75, request.priority());

        assertEquals(8, request.maxAttempts());

        assertEquals(
                Duration.ofSeconds(30),
                request.initialDelay()
        );

        assertEquals(
                Duration.ofMinutes(10),
                request.validityDuration()
        );
    }

    @Test
    void shouldAcceptEmptyObjectPayload() {

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        MAPPER.createObjectNode(),
                        KEY
                );

        assertTrue(request.payload().isEmpty());
    }

    // ========================================================
    // B. Required parameters
    // ========================================================

    @Test
    void shouldRejectNullNodeIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> CommandCreationRequest.withDefaults(
                        null,
                        CommandType.NO_OP,
                        payload(),
                        KEY
                )
        );
    }

    @Test
    void shouldRejectNullCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> CommandCreationRequest.withDefaults(
                        NODE_ID,
                        null,
                        payload(),
                        KEY
                )
        );
    }

    @Test
    void shouldRejectNullIdempotencyKey() {

        assertThrows(
                NullPointerException.class,
                () -> CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        null
                )
        );
    }

    @Test
    void shouldRejectNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        null,
                        KEY
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "\"text\"",
            "123",
            "true",
            "null"
    })
    void shouldRejectNonObjectPayload(String json)
            throws Exception {

        JsonNode invalidPayload = MAPPER.readTree(json);

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        invalidPayload,
                        KEY
                )
        );
    }

    // ========================================================
    // C. Version and priority
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 2, 100})
    void shouldRejectUnsupportedPayloadVersion(int version) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        version,
                        KEY,
                        0,
                        3,
                        Duration.ZERO,
                        Duration.ofMinutes(5)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 50, 99, 100})
    void shouldAcceptValidPriority(int priority) {

        CommandCreationRequest request = create(
                NODE_ID,
                CommandType.NO_OP,
                payload(),
                1,
                KEY,
                priority,
                3,
                Duration.ZERO,
                Duration.ofMinutes(5)
        );

        assertEquals(priority, request.priority());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101, 1000})
    void shouldRejectInvalidPriority(int priority) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        1,
                        KEY,
                        priority,
                        3,
                        Duration.ZERO,
                        Duration.ofMinutes(5)
                )
        );
    }

    // ========================================================
    // D. Attempt limits
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 10})
    void shouldAcceptValidAttemptLimit(int maxAttempts) {

        CommandCreationRequest request = create(
                NODE_ID,
                CommandType.NO_OP,
                payload(),
                1,
                KEY,
                0,
                maxAttempts,
                Duration.ZERO,
                Duration.ofMinutes(5)
        );

        assertEquals(maxAttempts, request.maxAttempts());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 11, 100})
    void shouldRejectInvalidAttemptLimit(int maxAttempts) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        1,
                        KEY,
                        0,
                        maxAttempts,
                        Duration.ZERO,
                        Duration.ofMinutes(5)
                )
        );
    }

    // ========================================================
    // E. Scheduling validation
    // ========================================================

    @Test
    void shouldRejectNullInitialDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        null,
                        Duration.ofMinutes(5)
                )
        );
    }

    @Test
    void shouldRejectNullValidity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ZERO,
                        null
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 3601, 86400})
    void shouldRejectInvalidDelay(long seconds) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ofSeconds(seconds),
                        Duration.ofHours(24)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 86401})
    void shouldRejectInvalidValidity(long seconds) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ZERO,
                        Duration.ofSeconds(seconds)
                )
        );
    }

    @Test
    void shouldRejectEqualSchedulingBoundaries() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(60)
                )
        );
    }

    @Test
    void shouldRejectDelayGreaterThanValidity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ofSeconds(61),
                        Duration.ofSeconds(60)
                )
        );
    }

    @Test
    void shouldRejectUnsupportedDelayPrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ofNanos(999),
                        Duration.ofMinutes(5)
                )
        );
    }

    @Test
    void shouldRejectUnsupportedValidityPrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createWithScheduling(
                        Duration.ZERO,
                        Duration.ofSeconds(1).plusNanos(999)
                )
        );
    }

    @Test
    void shouldAcceptMaximumSchedulingConfiguration() {

        CommandCreationRequest request =
                createWithScheduling(
                        Duration.ofHours(1),
                        Duration.ofHours(24)
                );

        assertEquals(
                Duration.ofHours(1),
                request.initialDelay()
        );

        assertEquals(
                Duration.ofHours(24),
                request.validityDuration()
        );
    }

    // ========================================================
    // F. Immutability and diagnostics
    // ========================================================

    @Test
    void shouldDefensivelyCopyInputPayload() {

        ObjectNode input = payload();

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        input,
                        KEY
                );

        input.put("message", "Modified");

        assertEquals(
                "Creation request test",
                request.payload().get("message").asText()
        );
    }

    @Test
    void shouldDefensivelyCopyReturnedPayload() {

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        KEY
                );

        ObjectNode returnedPayload =
                (ObjectNode) request.payload();

        returnedPayload.put("message", "Modified");

        assertEquals(
                "Creation request test",
                request.payload().get("message").asText()
        );
    }

    @Test
    void shouldDefensivelyCopyNestedJsonObjects() {

        ObjectNode input = MAPPER.createObjectNode();

        ObjectNode nested =
                input.putObject("nested");

        nested.put("value", "original");

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        input,
                        KEY
                );

        nested.put("value", "modified");

        assertEquals(
                "original",
                request.payload()
                        .get("nested")
                        .get("value")
                        .asText()
        );
    }

    @Test
    void shouldRedactPayloadInDiagnosticRepresentation() {

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        MAPPER.createObjectNode()
                                .put(
                                        "message",
                                        "sensitive-test-value"
                                ),
                        KEY
                );

        assertTrue(
                request.toString().contains(
                        "payload=REDACTED"
                )
        );

        assertFalse(
                request.toString().contains(
                        "sensitive-test-value"
                )
        );
    }

    @Test
    void shouldSupportRecordValueEquality() {

        CommandCreationRequest first =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        KEY
                );

        CommandCreationRequest second =
                CommandCreationRequest.withDefaults(
                        NODE_ID,
                        CommandType.NO_OP,
                        payload(),
                        KEY
                );

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }
}