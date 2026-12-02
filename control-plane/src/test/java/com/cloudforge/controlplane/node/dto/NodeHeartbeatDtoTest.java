
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NodeHeartbeatDtoTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "123e4567-e89b-42d3-a456-426614174000"
            );

    private static final Instant SERVER_TIME =
            Instant.parse("2026-11-30T11:15:10Z");

    private static ValidatorFactory validatorFactory;

    private static Validator validator;

    private static ObjectMapper mapper;


    @BeforeAll
    static void setUp() {

        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        validator = validatorFactory.getValidator();

        mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(
                        SerializationFeature
                                .WRITE_DATES_AS_TIMESTAMPS
                );
    }


    @AfterAll
    static void tearDown() {

        if (validatorFactory != null) {

            validatorFactory.close();
        }
    }


    private NodeHeartbeatRequest validRequest() {

        return new NodeHeartbeatRequest(
                1L,
                1L,
                24.5,
                1536L,
                40960L,
                0
        );
    }


    private NodeHeartbeatRequest requestWithCpu(
            Double cpuUsage
    ) {

        return new NodeHeartbeatRequest(
                1L,
                1L,
                cpuUsage,
                1536L,
                40960L,
                0
        );
    }


    private NodeHeartbeatResponse validResponse() {

        return new NodeHeartbeatResponse(
                NODE_ID,
                1L,
                1L,
                NodeStatus.REGISTERING,
                true,
                10,
                SERVER_TIME
        );
    }


    // ==========================================
    // Basic request validation
    // ==========================================

    @Test
    void shouldAcceptValidHeartbeatRequest() {

        assertTrue(
                validator.validate(
                        validRequest()
                ).isEmpty()
        );
    }


    @Test
    void shouldAcceptOptionalDiskFreeValue() {

        var request = new NodeHeartbeatRequest(
                1L,
                1L,
                24.5,
                1536L,
                null,
                0
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectMissingRequiredFields() {

        var request = new NodeHeartbeatRequest(
                null,
                null,
                null,
                null,
                null,
                null
        );

        assertEquals(
                5,
                validator.validate(request).size()
        );
    }


    @Test
    void shouldRejectZeroRegistrationEpoch() {

        var request = new NodeHeartbeatRequest(
                0L,
                1L,
                24.5,
                1536L,
                null,
                0
        );

        assertFalse(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectZeroSequence() {

        var request = new NodeHeartbeatRequest(
                1L,
                0L,
                24.5,
                1536L,
                null,
                0
        );

        assertFalse(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectNegativeResourceMetrics() {

        var request = new NodeHeartbeatRequest(
                1L,
                1L,
                24.5,
                -1L,
                -1L,
                -1
        );

        assertEquals(
                3,
                validator.validate(request).size()
        );
    }


    @Test
    void shouldAcceptZeroResourceUtilization() {

        var request = new NodeHeartbeatRequest(
                1L,
                1L,
                0.0,
                0L,
                0L,
                0
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    // ==========================================
    // CPU utilization validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(doubles = {
            0.0,
            0.01,
            24.5,
            50.0,
            99.99,
            100.0
    })
    void shouldAcceptValidCpuUsage(
            double cpuUsage
    ) {

        assertTrue(
                validator.validate(
                        requestWithCpu(cpuUsage)
                ).isEmpty()
        );
    }


    @ParameterizedTest
    @ValueSource(doubles = {
            -0.01,
            -100.0,
            100.01,
            150.0,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
    })
    void shouldRejectInvalidCpuUsage(
            double cpuUsage
    ) {

        var violations = validator.validate(
                requestWithCpu(cpuUsage)
        );

        assertFalse(violations.isEmpty());

        assertTrue(
                violations.stream().anyMatch(
                        violation ->
                                violation.getPropertyPath()
                                        .toString()
                                        .equals("cpuUsageValid")
                )
        );
    }


    @Test
    void shouldRejectMissingCpuUsage() {

        var violations = validator.validate(
                requestWithCpu(null)
        );

        assertEquals(
                1,
                violations.size()
        );

        assertEquals(
                "cpuUsagePercent",
                violations.iterator()
                        .next()
                        .getPropertyPath()
                        .toString()
        );
    }


    // ==========================================
    // Request JSON contract
    // ==========================================

    @Test
    void shouldDeserializeHeartbeatRequest()
            throws Exception {

        String json = """
                {
                    "registrationEpoch": 1,
                    "sequence": 5,
                    "cpuUsagePercent": 24.5,
                    "memoryUsedMib": 1536,
                    "diskFreeMib": 40960,
                    "runningWorkloads": 2
                }
                """;

        var request = mapper.readValue(
                json,
                NodeHeartbeatRequest.class
        );

        assertEquals(
                1L,
                request.registrationEpoch().longValue()
        );

        assertEquals(
                5L,
                request.sequence().longValue()
        );

        assertEquals(
                24.5,
                request.cpuUsagePercent().doubleValue()
        );

        assertEquals(
                1536L,
                request.memoryUsedMib().longValue()
        );

        assertEquals(
                40960L,
                request.diskFreeMib().longValue()
        );

        assertEquals(
                2,
                request.runningWorkloads().intValue()
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldExcludeValidationHelperFromJson()
            throws Exception {

        String json = mapper.writeValueAsString(
                validRequest()
        );

        JsonNode tree = mapper.readTree(json);

        assertEquals(
                6,
                tree.size()
        );

        assertFalse(
                tree.has("cpuUsageValid")
        );
    }


    // ==========================================
    // Response construction
    // ==========================================

    @Test
    void shouldConstructValidHeartbeatResponse() {

        var response = validResponse();

        assertEquals(
                NODE_ID,
                response.nodeId()
        );

        assertEquals(
                1L,
                response.registrationEpoch()
        );

        assertEquals(
                1L,
                response.acceptedSequence()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertTrue(
                response.reconciliationRequired()
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "REGISTERING",
                    "READY",
                    "SUSPECT",
                    "UNREACHABLE",
                    "DRAINING"
            }
    )
    void shouldAcceptPermittedNodeStatus(
            NodeStatus nodeStatus
    ) {

        assertDoesNotThrow(
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        nodeStatus,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "DISABLED",
                    "REMOVED"
            }
    )
    void shouldRejectForbiddenNodeStatus(
            NodeStatus nodeStatus
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        nodeStatus,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectInvalidResponseEpoch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        0L,
                        1L,
                        NodeStatus.REGISTERING,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectInvalidAcceptedSequence() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        0L,
                        NodeStatus.REGISTERING,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectInvalidHeartbeatInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        NodeStatus.REGISTERING,
                        true,
                        0,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectMissingNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> new NodeHeartbeatResponse(
                        null,
                        1L,
                        1L,
                        NodeStatus.REGISTERING,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectMissingNodeStatus() {

        assertThrows(
                NullPointerException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        null,
                        true,
                        10,
                        SERVER_TIME
                )
        );
    }


    @Test
    void shouldRejectMissingServerTime() {

        assertThrows(
                NullPointerException.class,
                () -> new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        NodeStatus.REGISTERING,
                        true,
                        10,
                        null
                )
        );
    }


    // ==========================================
    // Response JSON contract
    // ==========================================

    @Test
    void shouldSerializeApprovedResponseFields()
            throws Exception {

        String json = mapper.writeValueAsString(
                validResponse()
        );

        JsonNode tree = mapper.readTree(json);

        assertEquals(
                7,
                tree.size()
        );

        assertEquals(
                NODE_ID.toString(),
                tree.get("nodeId").asText()
        );

        assertEquals(
                1L,
                tree.get("registrationEpoch").asLong()
        );

        assertEquals(
                1L,
                tree.get("acceptedSequence").asLong()
        );

        assertEquals(
                "REGISTERING",
                tree.get("status").asText()
        );

        assertTrue(
                tree.get(
                        "reconciliationRequired"
                ).asBoolean()
        );

        assertEquals(
                10,
                tree.get(
                        "heartbeatIntervalSeconds"
                ).asInt()
        );

        assertEquals(
                SERVER_TIME.toString(),
                tree.get("serverTime").asText()
        );
    }
}
