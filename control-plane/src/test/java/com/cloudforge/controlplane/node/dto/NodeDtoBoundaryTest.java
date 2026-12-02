
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.controlplane.config.JsonConfiguration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

@JsonTest
@Import(JsonConfiguration.class)
class NodeDtoBoundaryTest {

    @Autowired
    private ObjectMapper mapper;

    private static ValidatorFactory validatorFactory;

    private static Validator validator;


    private static final String REGISTRATION_JSON = """
            {
                "enrollmentToken": "%s",
                "nodeName": "worker-01",
                "hostname": "worker-host",
                "platform": "linux",
                "architecture": "amd64",
                "osVersion": "Ubuntu 24.04",
                "agentVersion": "0.1.0",
                "cpuCapacityMillicores": 4000,
                "memoryCapacityMib": 4096,
                "diskCapacityMib": 51200
            }
            """.formatted("A".repeat(43));


    private static final String HEARTBEAT_JSON = """
            {
                "registrationEpoch": 1,
                "sequence": 5,
                "cpuUsagePercent": 24.5,
                "memoryUsedMib": 1536,
                "diskFreeMib": 40960,
                "runningWorkloads": 2
            }
            """;


    @BeforeAll
    static void setUp() {

        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        validator = validatorFactory.getValidator();
    }


    @AfterAll
    static void tearDown() {

        if (validatorFactory != null) {

            validatorFactory.close();
        }
    }


    private NodeRegistrationRequest readRegistration(
            String json
    ) throws JsonProcessingException {

        return mapper.readValue(
                json,
                NodeRegistrationRequest.class
        );
    }


    private NodeHeartbeatRequest readHeartbeat(
            String json
    ) throws JsonProcessingException {

        return mapper.readValue(
                json,
                NodeHeartbeatRequest.class
        );
    }


    // ==========================================
    // Valid JSON requests
    // ==========================================

    @Test
    void shouldAcceptValidRegistrationJson()
            throws Exception {

        var request = readRegistration(
                REGISTRATION_JSON
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldAcceptValidHeartbeatJson()
            throws Exception {

        var request = readHeartbeat(
                HEARTBEAT_JSON
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldAcceptIntegerCpuUsage()
            throws Exception {

        var request = readHeartbeat(
                HEARTBEAT_JSON.replace(
                        "24.5",
                        "24"
                )
        );

        assertEquals(
                24.0,
                request.cpuUsagePercent().doubleValue()
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    // ==========================================
    // Integer coercion
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"4000\"",
            "\"\"",
            "4000.5",
            "4000.0",
            "true",
            "false",
            "2147483648"
    })
    void shouldRejectInvalidCpuCapacityJson(
            String invalidValue
    ) {

        String json = REGISTRATION_JSON.replace(
                "\"cpuCapacityMillicores\": 4000",
                "\"cpuCapacityMillicores\": "
                        + invalidValue
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readRegistration(json)
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "\"5\"",
            "\"\"",
            "5.9",
            "5.0",
            "true",
            "false",
            "9223372036854775808"
    })
    void shouldRejectInvalidSequenceJson(
            String invalidValue
    ) {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5",
                "\"sequence\": " + invalidValue
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    // ==========================================
    // Floating-point coercion
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"24.5\"",
            "\"\"",
            "\"NaN\"",
            "\"Infinity\"",
            "true",
            "false",
            "NaN",
            "Infinity"
    })
    void shouldRejectInvalidCpuUsageJson(
            String invalidValue
    ) {

        String json = HEARTBEAT_JSON.replace(
                "\"cpuUsagePercent\": 24.5",
                "\"cpuUsagePercent\": "
                        + invalidValue
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    // ==========================================
    // String coercion
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "123",
            "24.5",
            "true",
            "false"
    })
    void shouldRejectNonStringNodeName(
            String invalidValue
    ) {

        String json = REGISTRATION_JSON.replace(
                "\"nodeName\": \"worker-01\"",
                "\"nodeName\": " + invalidValue
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readRegistration(json)
        );
    }


    // ==========================================
    // JSON structure validation
    // ==========================================

    @Test
    void shouldRejectUnknownRegistrationProperty() {

        String json = REGISTRATION_JSON.replace(
                "\"nodeName\": \"worker-01\"",
                """
                "nodeName": "worker-01",
                "administrator": true
                """
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readRegistration(json)
        );
    }


    @Test
    void shouldRejectUnknownHeartbeatProperty() {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5",
                """
                "sequence": 5,
                "status": "READY"
                """
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    @Test
    void shouldRejectDuplicateHeartbeatSequence() {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5",
                """
                "sequence": 5,
                "sequence": 6
                """
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    @Test
    void shouldRejectDuplicateEnrollmentToken() {

        String json = REGISTRATION_JSON.replace(
                "\"nodeName\": \"worker-01\"",
                """
                "nodeName": "worker-01",
                "enrollmentToken": "duplicate-token"
                """
        );

        assertThrows(
                JsonProcessingException.class,
                () -> readRegistration(json)
        );
    }


    @Test
    void shouldRejectTrailingJsonObject() {

        String json = HEARTBEAT_JSON + "{}";

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    @Test
    void shouldRejectTrailingJsonNumber() {

        String json = HEARTBEAT_JSON + "123";

        assertThrows(
                JsonProcessingException.class,
                () -> readHeartbeat(json)
        );
    }


    // ==========================================
    // Registration boundary validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {1, 127, 128})
    void shouldAcceptValidNodeNameLength(
            int length
    ) throws Exception {

        String json = REGISTRATION_JSON.replace(
                "worker-01",
                "a".repeat(length)
        );

        assertTrue(
                validator.validate(
                        readRegistration(json)
                ).isEmpty()
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {129, 256})
    void shouldRejectExcessiveNodeNameLength(
            int length
    ) throws Exception {

        String json = REGISTRATION_JSON.replace(
                "worker-01",
                "a".repeat(length)
        );

        var violations = validator.validate(
                readRegistration(json)
        );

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
    void shouldRejectNullCharacterInNodeName()
            throws Exception {

        String json = REGISTRATION_JSON.replace(
                "worker-01",
                "worker\\u000001"
        );

        assertFalse(
                validator.validate(
                        readRegistration(json)
                ).isEmpty()
        );
    }


    @Test
    void shouldRejectNullRequiredCapacity()
            throws Exception {

        String json = REGISTRATION_JSON.replace(
                "\"cpuCapacityMillicores\": 4000",
                "\"cpuCapacityMillicores\": null"
        );

        assertFalse(
                validator.validate(
                        readRegistration(json)
                ).isEmpty()
        );
    }


    @Test
    void shouldAcceptNullOptionalDiskCapacity()
            throws Exception {

        String json = REGISTRATION_JSON.replace(
                "\"diskCapacityMib\": 51200",
                "\"diskCapacityMib\": null"
        );

        var request = readRegistration(json);

        assertNull(request.diskCapacityMib());

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldDeferMissingEnrollmentTokenToSecurityService()
            throws Exception {

        String json = REGISTRATION_JSON.replace(
                "\"enrollmentToken\": \""
                        + "A".repeat(43)
                        + "\"",
                "\"enrollmentToken\": null"
        );

        var request = readRegistration(json);

        assertNull(request.enrollmentToken());

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    // ==========================================
    // Heartbeat boundary validation
    // ==========================================

    @Test
    void shouldRejectMissingSequence()
            throws Exception {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5,",
                ""
        );

        var request = readHeartbeat(json);

        assertNull(request.sequence());

        assertFalse(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectNullSequence()
            throws Exception {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5",
                "\"sequence\": null"
        );

        assertFalse(
                validator.validate(
                        readHeartbeat(json)
                ).isEmpty()
        );
    }


    @Test
    void shouldAcceptMaximumLongSequence()
            throws Exception {

        String json = HEARTBEAT_JSON.replace(
                "\"sequence\": 5",
                "\"sequence\": "
                        + Long.MAX_VALUE
        );

        var request = readHeartbeat(json);

        assertEquals(
                Long.MAX_VALUE,
                request.sequence().longValue()
        );

        assertTrue(
                validator.validate(request).isEmpty()
        );
    }


    @Test
    void shouldRejectCpuUsageAboveMaximum()
            throws Exception {

        String json = HEARTBEAT_JSON.replace(
                "24.5",
                "100.01"
        );

        assertFalse(
                validator.validate(
                        readHeartbeat(json)
                ).isEmpty()
        );
    }


    @Test
    void shouldRejectOverflowingCpuUsage() {

        String json = HEARTBEAT_JSON.replace(
                "24.5",
                "1e309"
        );

        try {

            var request = readHeartbeat(json);

            assertFalse(
                    validator.validate(request).isEmpty()
            );

        } catch (JsonProcessingException exception) {

            // Rejection during JSON binding is also valid.
        }
    }


    // ==========================================
    // Secret serialization protection
    // ==========================================

    @Test
    void shouldNotSerializeEnrollmentToken()
            throws Exception {

        var request = readRegistration(
                REGISTRATION_JSON
        );

        var json = mapper.readTree(
                mapper.writeValueAsString(request)
        );

        assertFalse(json.has("enrollmentToken"));

        assertFalse(
                json.toString().contains(
                        "A".repeat(43)
                )
        );
    }


    @Test
    void shouldNotSerializeCpuValidationHelper()
            throws Exception {

        var request = readHeartbeat(
                HEARTBEAT_JSON
        );

        var json = mapper.readTree(
                mapper.writeValueAsString(request)
        );

        assertFalse(json.has("cpuUsageValid"));

        assertEquals(6, json.size());
    }
}
