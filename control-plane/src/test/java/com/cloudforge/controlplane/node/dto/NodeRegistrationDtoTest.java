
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

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NodeRegistrationDtoTest {

    private static final String TEST_SECRET =
            "A".repeat(43);

    private static final UUID NODE_ID =
            UUID.fromString(
                    "123e4567-e89b-42d3-a456-426614174000"
            );

    private static final Instant REGISTERED_AT =
            Instant.parse("2026-11-30T10:00:00Z");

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


    private NodeRegistrationRequest validRequest() {

        return new NodeRegistrationRequest(
                TEST_SECRET,
                "worker-01",
                "cloudforge-worker-01",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                4096L,
                51200L
        );
    }


    private NodeRegistrationResponse validResponse() {

        return new NodeRegistrationResponse(
                NODE_ID,
                "worker-01",
                NodeStatus.REGISTERING,
                1L,
                TEST_SECRET,
                10,
                REGISTERED_AT
        );
    }


    // ==========================================
    // Request validation
    // ==========================================

    @Test
    void shouldAcceptValidRegistrationRequest() {

        var violations =
                validator.validate(validRequest());

        assertTrue(violations.isEmpty());
    }


    @Test
    void shouldRejectBlankNodeName() {

        var request = new NodeRegistrationRequest(
                TEST_SECRET,
                " ",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                4096L,
                null
        );

        var violations =
                validator.validate(request);

        assertTrue(
                violations.stream().anyMatch(
                        violation ->
                                violation.getPropertyPath()
                                        .toString()
                                        .equals("nodeName")
                )
        );
    }


    @Test
    void shouldAcceptOptionalDiskCapacityAndOsVersion() {

        var request = new NodeRegistrationRequest(
                TEST_SECRET,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                4096L,
                null
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectMissingCpuCapacity() {

        var request = new NodeRegistrationRequest(
                TEST_SECRET,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                null,
                4096L,
                null
        );

        var violations =
                validator.validate(request);

        assertTrue(
                violations.stream().anyMatch(
                        violation ->
                                violation.getPropertyPath()
                                        .toString()
                                        .equals(
                                                "cpuCapacityMillicores"
                                        )
                )
        );
    }


    // ==========================================
    // Request secret protection
    // ==========================================

    @Test
    void shouldDeserializeEnrollmentToken()
            throws Exception {

        String json = """
                {
                    "enrollmentToken": "%s",
                    "nodeName": "worker-01",
                    "hostname": "worker-host",
                    "platform": "linux",
                    "architecture": "amd64",
                    "agentVersion": "0.1.0",
                    "cpuCapacityMillicores": 4000,
                    "memoryCapacityMib": 4096
                }
                """.formatted(TEST_SECRET);

        var request = mapper.readValue(
                json,
                NodeRegistrationRequest.class
        );

        assertEquals(
                TEST_SECRET,
                request.enrollmentToken()
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldExcludeEnrollmentTokenFromSerialization()
            throws Exception {

        String json = mapper.writeValueAsString(
                validRequest()
        );

        JsonNode tree = mapper.readTree(json);

        assertFalse(
                tree.has("enrollmentToken")
        );

        assertFalse(
                json.contains(TEST_SECRET)
        );
    }


    @Test
    void shouldRedactRequestToString() {

        String output =
                validRequest().toString();

        assertFalse(
                output.contains(TEST_SECRET)
        );

        assertTrue(
                output.contains("REDACTED")
        );
    }


    // ==========================================
    // Response contract
    // ==========================================

    @Test
    void shouldConstructValidRegistrationResponse() {

        var response = validResponse();

        assertEquals(
                NODE_ID,
                response.nodeId()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertEquals(
                1L,
                response.registrationEpoch()
        );

        assertEquals(
                TEST_SECRET,
                response.credential()
        );
    }


    @Test
    void shouldRejectInvalidInitialNodeStatus() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeRegistrationResponse(
                        NODE_ID,
                        "worker-01",
                        NodeStatus.READY,
                        1L,
                        TEST_SECRET,
                        10,
                        REGISTERED_AT
                )
        );
    }


    @Test
    void shouldRejectInvalidInitialRegistrationEpoch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeRegistrationResponse(
                        NODE_ID,
                        "worker-01",
                        NodeStatus.REGISTERING,
                        2L,
                        TEST_SECRET,
                        10,
                        REGISTERED_AT
                )
        );
    }


    @Test
    void shouldRejectNonCanonicalCredential() {

        String invalidCredential =
                "A".repeat(42) + "B";

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodeRegistrationResponse(
                        NODE_ID,
                        "worker-01",
                        NodeStatus.REGISTERING,
                        1L,
                        invalidCredential,
                        10,
                        REGISTERED_AT
                )
        );
    }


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
                "worker-01",
                tree.get("nodeName").asText()
        );

        assertEquals(
                "REGISTERING",
                tree.get("status").asText()
        );

        assertEquals(
                1L,
                tree.get("registrationEpoch").asLong()
        );

        assertEquals(
                TEST_SECRET,
                tree.get("credential").asText()
        );

        assertEquals(
                10,
                tree.get(
                        "heartbeatIntervalSeconds"
                ).asInt()
        );

        assertEquals(
                REGISTERED_AT.toString(),
                tree.get("registeredAt").asText()
        );
    }


    @Test
    void shouldRedactResponseToString() {

        String output =
                validResponse().toString();

        assertFalse(
                output.contains(TEST_SECRET)
        );

        assertTrue(
                output.contains(
                        "credential=REDACTED"
                )
        );
    }
}
