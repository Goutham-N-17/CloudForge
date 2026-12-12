package com.cloudforge.agent.dto;

import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class AgentCommandClaimRequestTest {

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ========================================================
    // A. Valid registration epochs
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            2L,
            100L,
            Integer.MAX_VALUE,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveRegistrationEpoch(
            long epoch
    ) {

        AgentCommandClaimRequest request =
                new AgentCommandClaimRequest(epoch);

        assertEquals(
                epoch,
                request.registrationEpoch()
        );
    }

    // ========================================================
    // B. Invalid registration epochs
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            -100L,
            Long.MIN_VALUE
    })
    void shouldRejectNonPositiveRegistrationEpoch(
            long epoch
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new AgentCommandClaimRequest(epoch)
                );

        assertEquals(
                "Registration epoch must be positive",
                exception.getMessage()
        );
    }

    // ========================================================
    // C. JSON serialization contract
    // ========================================================

    @Test
    void shouldSerializeExpectedJsonContract()
            throws Exception {

        AgentCommandClaimRequest request =
                new AgentCommandClaimRequest(1L);

        String json =
                mapper.writeValueAsString(request);

        JsonNode root =
                mapper.readTree(json);

        assertTrue(root.isObject());

        assertEquals(1, root.size());

        assertTrue(
                root.get("registrationEpoch")
                        .isIntegralNumber()
        );

        assertEquals(
                1L,
                root.get("registrationEpoch")
                        .longValue()
        );
    }

    @Test
    void shouldPreserveMaximumLongDuringSerialization()
            throws Exception {

        AgentCommandClaimRequest request =
                new AgentCommandClaimRequest(
                        Long.MAX_VALUE
                );

        JsonNode root = mapper.readTree(
                mapper.writeValueAsString(request)
        );

        assertEquals(
                Long.MAX_VALUE,
                root.get("registrationEpoch")
                        .longValue()
        );
    }

    @Test
    void shouldNotSerializeCredentialsOrNodeIdentity()
            throws Exception {

        JsonNode root = mapper.readTree(
                mapper.writeValueAsString(
                        new AgentCommandClaimRequest(1L)
                )
        );

        assertFalse(root.has("credential"));

        assertFalse(root.has("nodeId"));

        assertFalse(root.has("leaseToken"));

        assertEquals(1, root.size());
    }

    // ========================================================
    // D. Record equality contract
    // ========================================================

    @Test
    void shouldProvideValueBasedEquality() {

        AgentCommandClaimRequest first =
                new AgentCommandClaimRequest(10L);

        AgentCommandClaimRequest second =
                new AgentCommandClaimRequest(10L);

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }

    @Test
    void shouldDistinguishDifferentRegistrationEpochs() {

        assertNotEquals(
                new AgentCommandClaimRequest(1L),
                new AgentCommandClaimRequest(2L)
        );
    }
}