package com.cloudforge.controlplane.command.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonMappingException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class CommandClaimRequestTest {

    private final ObjectMapper objectMapper =
            new ObjectMapper();

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            2L,
            25L,
            1000L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveRegistrationEpoch(
            long epoch
    ) {

        CommandClaimRequest request =
                new CommandClaimRequest(epoch);

        assertEquals(epoch, request.registrationEpoch().longValue());
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            -25L,
            Long.MIN_VALUE
    })
    void shouldRejectNonPositiveRegistrationEpoch(
            long epoch
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandClaimRequest(epoch)
        );
    }

    @Test
    void shouldRejectNullRegistrationEpoch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandClaimRequest(null)
        );
    }

    @Test
    void shouldDeserializeValidRequest()
            throws Exception {

        CommandClaimRequest request =
                objectMapper.readValue(
                        """
                        {
                            "registrationEpoch": 12
                        }
                        """,
                        CommandClaimRequest.class
                );

        assertEquals(
                12L,
                request.registrationEpoch().longValue()
        );
    }

    @Test
    void shouldRejectMissingEpochDuringDeserialization() {

        assertThrows(
                JsonMappingException.class,
                () -> objectMapper.readValue(
                        "{}",
                        CommandClaimRequest.class
                )
        );
    }

    @Test
    void shouldRejectNullEpochDuringDeserialization() {

        assertThrows(
                JsonMappingException.class,
                () -> objectMapper.readValue(
                        """
                        {
                            "registrationEpoch": null
                        }
                        """,
                        CommandClaimRequest.class
                )
        );
    }

    @Test
    void shouldRejectZeroEpochDuringDeserialization() {

        assertThrows(
                JsonMappingException.class,
                () -> objectMapper.readValue(
                        """
                        {
                            "registrationEpoch": 0
                        }
                        """,
                        CommandClaimRequest.class
                )
        );
    }

    @Test
    void shouldRejectNegativeEpochDuringDeserialization() {

        assertThrows(
                JsonMappingException.class,
                () -> objectMapper.readValue(
                        """
                        {
                            "registrationEpoch": -1
                        }
                        """,
                        CommandClaimRequest.class
                )
        );
    }

    @Test
    void shouldSerializeRegistrationEpoch()
            throws Exception {

        CommandClaimRequest request =
                new CommandClaimRequest(7L);

        String json =
                objectMapper.writeValueAsString(request);

        assertEquals(
                7L,
                objectMapper.readTree(json)
                        .get("registrationEpoch")
                        .asLong()
        );
    }

    @Test
    void shouldSupportRecordValueEquality() {

        assertEquals(
                new CommandClaimRequest(5L),
                new CommandClaimRequest(5L)
        );

        assertNotEquals(
                new CommandClaimRequest(5L),
                new CommandClaimRequest(6L)
        );
    }
}