package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultValidationExceptionContractTest {

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final String LEASE_TOKEN =
            "A".repeat(43);

    private ObjectMapper mapper;

    private CommandResultValidator validator;

    @BeforeEach
    void setUp() {

        mapper = new ObjectMapper();

        validator = new CommandResultValidator(mapper);
    }

    private CommandResultRequest successfulRequest(
            ObjectNode result
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                1L,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                result,
                null,
                null
        );
    }

    private void assertValidationException(
            CommandResultRequest request
    ) {

        CommandResultValidationException exception =
                assertThrowsExactly(

                        CommandResultValidationException.class,

                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        assertNull(exception.getCause());
    }

    // ========================================================
    // A. Invalid successful NO_OP content — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"acknowledged\":false}",
            "{\"acknowledged\":\"true\"}",
            "{\"acknowledged\":true,\"extra\":1}"
    })
    void shouldThrowExactValidationExceptionForInvalidResult(
            String json
    ) throws Exception {

        ObjectNode result =
                (ObjectNode) mapper.readTree(json);

        CommandResultRequest request =
                successfulRequest(result);

        assertValidationException(request);
    }

    // ========================================================
    // B. Invalid failed NO_OP content — 1 test
    // ========================================================

    @Test
    void shouldThrowExactValidationExceptionForFailedResultObject() {

        ObjectNode result =
                mapper.createObjectNode();

        result.put(
                "detail",
                "Unexpected result object"
        );

        CommandResultRequest request =
                new CommandResultRequest(
                        ATTEMPT_ID,
                        1L,
                        LEASE_TOKEN,
                        CommandAttemptStatus.FAILED,
                        result,
                        "EXECUTION_FAILED",
                        null
                );

        assertValidationException(request);
    }

    // ========================================================
    // C. Oversized execution result — 1 test
    // ========================================================

    @Test
    void shouldThrowExactValidationExceptionForOversizedResult() {

        ObjectNode result =
                mapper.createObjectNode();

        result.put(
                "data",
                "A".repeat(
                        CommandLimits.MAX_RESULT_BYTES + 1
                )
        );

        CommandResultRequest request =
                successfulRequest(result);

        CommandResultValidationException exception =
                assertThrowsExactly(

                        CommandResultValidationException.class,

                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }
}