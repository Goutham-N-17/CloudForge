package com.cloudforge.agent.dto;

import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AgentRegistrationResponseTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final String NODE_NAME =
            "cloudforge-node-01";

    // Fictional test credential only.
    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant REGISTERED_AT =
            Instant.parse(
                    "2026-12-05T06:00:00Z"
            );

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ==========================================
    // Reusable test fixtures
    // ==========================================

    private AgentRegistrationResponse validResponse() {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                NodeStatus.REGISTERING,
                1L,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    private AgentRegistrationResponse withNodeName(
            String nodeName
    ) {

        return new AgentRegistrationResponse(
                NODE_ID,
                nodeName,
                NodeStatus.REGISTERING,
                1L,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    private AgentRegistrationResponse withStatus(
            NodeStatus status
    ) {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                status,
                1L,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    private AgentRegistrationResponse withEpoch(
            long epoch
    ) {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                NodeStatus.REGISTERING,
                epoch,
                CREDENTIAL,
                10,
                REGISTERED_AT
        );
    }

    private AgentRegistrationResponse withCredential(
            String credential
    ) {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                NodeStatus.REGISTERING,
                1L,
                credential,
                10,
                REGISTERED_AT
        );
    }

    private AgentRegistrationResponse withHeartbeatInterval(
            int interval
    ) {

        return new AgentRegistrationResponse(
                NODE_ID,
                NODE_NAME,
                NodeStatus.REGISTERING,
                1L,
                CREDENTIAL,
                interval,
                REGISTERED_AT
        );
    }

    private ObjectNode validJsonResponse() {

        ObjectNode response =
                mapper.createObjectNode();

        response.put("nodeId", NODE_ID.toString());

        response.put("nodeName", NODE_NAME);

        response.put("status", "REGISTERING");

        response.put("registrationEpoch", 1L);

        response.put("credential", CREDENTIAL);

        response.put("heartbeatIntervalSeconds", 10);

        response.put(
                "registeredAt",
                REGISTERED_AT.toString()
        );

        return response;
    }

    // ==========================================
    // Valid response
    // ==========================================

    @Test
    void shouldCreateValidRegistrationResponse() {

        AgentRegistrationResponse response =
                validResponse();

        assertAll(

                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),

                () -> assertEquals(
                        NODE_NAME,
                        response.nodeName()
                ),

                () -> assertEquals(
                        NodeStatus.REGISTERING,
                        response.status()
                ),

                () -> assertEquals(
                        1L,
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        CREDENTIAL,
                        response.credential()
                ),

                () -> assertEquals(
                        10,
                        response.heartbeatIntervalSeconds()
                ),

                () -> assertEquals(
                        REGISTERED_AT,
                        response.registeredAt()
                )
        );
    }

    // ==========================================
    // Node ID validation
    // ==========================================

    @Test
    void shouldRejectMissingNodeId() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> new AgentRegistrationResponse(
                                null,
                                NODE_NAME,
                                NodeStatus.REGISTERING,
                                1L,
                                CREDENTIAL,
                                10,
                                REGISTERED_AT
                        )
                );

        assertEquals(
                "Node ID is required",
                exception.getMessage()
        );
    }

    // ==========================================
    // Node name validation
    // ==========================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "   ",
            "\t",
            "\n",
            "\u0000",
            "node\u0000name"
    })
    void shouldRejectInvalidNodeNames(
            String nodeName
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withNodeName(nodeName)
        );
    }

    @Test
    void shouldRejectOversizedNodeName() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withNodeName(
                        "N".repeat(129)
                )
        );
    }

    @Test
    void shouldAcceptMaximumLengthNodeName() {

        String nodeName =
                "N".repeat(128);

        assertEquals(
                nodeName,
                withNodeName(nodeName).nodeName()
        );
    }

    @Test
    void shouldPreserveReturnedNodeName() {

        String nodeName =
                " cloudforge-node-01 ";

        assertEquals(
                nodeName,
                withNodeName(nodeName).nodeName()
        );
    }

    // ==========================================
    // Lifecycle status validation
    // ==========================================

    @Test
    void shouldAcceptRegisteringStatus() {

        assertEquals(
                NodeStatus.REGISTERING,

                withStatus(
                        NodeStatus.REGISTERING
                ).status()
        );
    }

    @Test
    void shouldRejectNullStatus() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withStatus(null)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"REGISTERING"},
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonRegisteringStatus(
            NodeStatus status
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withStatus(status)
                );

        assertEquals(
                "Initial node status must be REGISTERING",
                exception.getMessage()
        );
    }

    // ==========================================
    // Registration epoch validation
    // ==========================================

    @Test
    void shouldAcceptInitialRegistrationEpoch() {

        assertEquals(
                1L,
                withEpoch(1L).registrationEpoch()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            -1L,
            0L,
            2L,
            100L,
            Long.MIN_VALUE,
            Long.MAX_VALUE
    })
    void shouldRejectInvalidRegistrationEpoch(
            long epoch
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withEpoch(epoch)
                );

        assertEquals(
                "Initial registration epoch must be 1",
                exception.getMessage()
        );
    }

    // ==========================================
    // Credential validation
    // ==========================================

    @Test
    void shouldAcceptCanonicalCredential() {

        assertEquals(
                CREDENTIAL,

                withCredential(
                        CREDENTIAL
                ).credential()
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "\n",
            "invalid-credential",
            "short",
            "\u0000"
    })
    void shouldRejectMalformedCredentials(
            String credential
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCredential(credential)
        );
    }

    @Test
    void shouldRejectNoncanonicalCredential() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCredential(
                        "A".repeat(42) + "B"
                )
        );
    }

    @Test
    void shouldRejectPaddedCredential() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCredential(
                        CREDENTIAL + "="
                )
        );
    }

    @Test
    void shouldNotTrimCredential() {

        assertThrows(
                IllegalArgumentException.class,

                () -> withCredential(
                        " " + CREDENTIAL
                )
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> withCredential(
                        CREDENTIAL + " "
                )
        );
    }

    // ==========================================
    // Heartbeat interval validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            -1,
            -100,
            Integer.MIN_VALUE
    })
    void shouldRejectNonpositiveHeartbeatInterval(
            int interval
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withHeartbeatInterval(
                                interval
                        )
                );

        assertEquals(
                "Heartbeat interval must be positive",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            10,
            60,
            Integer.MAX_VALUE
    })
    void shouldAcceptPositiveHeartbeatInterval(
            int interval
    ) {

        assertEquals(
                interval,

                withHeartbeatInterval(interval)
                        .heartbeatIntervalSeconds()
        );
    }

    // ==========================================
    // Registration timestamp validation
    // ==========================================

    @Test
    void shouldRejectMissingRegistrationTimestamp() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> new AgentRegistrationResponse(
                                NODE_ID,
                                NODE_NAME,
                                NodeStatus.REGISTERING,
                                1L,
                                CREDENTIAL,
                                10,
                                null
                        )
                );

        assertEquals(
                "Registration timestamp is required",
                exception.getMessage()
        );
    }

    // ==========================================
    // Credential deserialization
    // ==========================================

    @Test
    void shouldDeserializeCredentialFromServerJson()
            throws JsonProcessingException {

        AgentRegistrationResponse response =
                mapper.readValue(
                        validJsonResponse().toString(),

                        AgentRegistrationResponse.class
                );

        assertEquals(
                CREDENTIAL,
                response.credential()
        );

        assertEquals(
                validResponse(),
                response
        );
    }

    @Test
    void shouldRejectMissingCredentialDuringDeserialization() {

        ObjectNode json = validJsonResponse();

        json.remove("credential");

        assertThrows(
                JsonProcessingException.class,

                () -> mapper.readValue(
                        json.toString(),

                        AgentRegistrationResponse.class
                )
        );
    }

    @Test
    void shouldRejectNullCredentialDuringDeserialization() {

        ObjectNode json = validJsonResponse();

        json.putNull("credential");

        assertThrows(
                JsonProcessingException.class,

                () -> mapper.readValue(
                        json.toString(),

                        AgentRegistrationResponse.class
                )
        );
    }

    // ==========================================
    // Credential serialization protection
    // ==========================================

    @Test
    void shouldOmitCredentialFromSerializedJson()
            throws JsonProcessingException {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        JsonNode root =
                mapper.readTree(json);

        assertFalse(
                root.has("credential")
        );

        assertFalse(
                json.contains(CREDENTIAL)
        );
    }

    @Test
    void shouldSerializeOnlyNoncredentialProperties()
            throws JsonProcessingException {

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validResponse()
                        )
                );

        Set<String> fields =
                new HashSet<>();

        root.fieldNames()
                .forEachRemaining(fields::add);

        assertEquals(

                Set.of(
                        "nodeId",
                        "nodeName",
                        "status",
                        "registrationEpoch",
                        "heartbeatIntervalSeconds",
                        "registeredAt"
                ),

                fields
        );

        assertEquals(
                6,
                root.size()
        );
    }

    @Test
    void shouldPreserveNoncredentialJsonValues()
            throws JsonProcessingException {

        JsonNode root =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validResponse()
                        )
                );

        assertAll(

                () -> assertEquals(
                        NODE_ID.toString(),
                        root.get("nodeId").textValue()
                ),

                () -> assertEquals(
                        NODE_NAME,
                        root.get("nodeName").textValue()
                ),

                () -> assertEquals(
                        "REGISTERING",
                        root.get("status").textValue()
                ),

                () -> assertTrue(
                        root.get("registrationEpoch")
                                .isIntegralNumber()
                ),

                () -> assertEquals(
                        1L,
                        root.get("registrationEpoch")
                                .longValue()
                ),

                () -> assertEquals(
                        10,
                        root.get("heartbeatIntervalSeconds")
                                .intValue()
                ),

                () -> assertEquals(
                        REGISTERED_AT.toString(),
                        root.get("registeredAt").textValue()
                )
        );
    }

    @Test
    void shouldNotTreatSerializedResponseAsPersistentIdentity()
            throws JsonProcessingException {

        String serialized =
                mapper.writeValueAsString(
                        validResponse()
                );

        assertThrows(
                JsonProcessingException.class,

                () -> mapper.readValue(
                        serialized,

                        AgentRegistrationResponse.class
                )
        );
    }

    // ==========================================
    // Diagnostic redaction
    // ==========================================

    @Test
    void shouldRedactCredentialInToString() {

        String diagnostic =
                validResponse().toString();

        assertTrue(
                diagnostic.contains(
                        "credential=REDACTED"
                )
        );

        assertFalse(
                diagnostic.contains(CREDENTIAL)
        );
    }

    @Test
    void shouldRedactNodeNameInToString() {

        String diagnostic =
                validResponse().toString();

        assertTrue(
                diagnostic.contains(
                        "nodeName=REDACTED"
                )
        );

        assertFalse(
                diagnostic.contains(NODE_NAME)
        );
    }

    @Test
    void shouldPreserveSafeDiagnosticFields() {

        String diagnostic =
                validResponse().toString();

        assertTrue(
                diagnostic.contains(
                        NODE_ID.toString()
                )
        );

        assertTrue(
                diagnostic.contains(
                        "status=REGISTERING"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "registrationEpoch=1"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "heartbeatIntervalSeconds=10"
                )
        );

        assertTrue(
                diagnostic.contains(
                        REGISTERED_AT.toString()
                )
        );
    }

    @Test
    void shouldNotExposeMalformedCredentialInException() {

        String fictionalSecret =
                "fictional-sensitive-node-credential";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withCredential(
                                fictionalSecret
                        )
                );

        assertEquals(
                "Invalid CloudForge secret format",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(
                exception.getCause()
        );
    }

    @Test
    void shouldNotExposeInvalidNodeNameInException() {

        String fictionalNodeName =
                "private-node-name-".repeat(20);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> withNodeName(
                                fictionalNodeName
                        )
                );

        assertEquals(
                "Invalid registered node name",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(fictionalNodeName)
        );
    }
}