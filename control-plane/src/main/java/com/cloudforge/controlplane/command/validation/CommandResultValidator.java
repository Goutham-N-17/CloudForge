package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.WorkloadCommandResult;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Validates command-specific execution result contracts.
 *
 * General request invariants are enforced by
 * CommandResultRequest.
 *
 * This component validates serialized result size
 * and command-specific result semantics.
 *
 * Authentication, ownership, lease validity and
 * transactional lifecycle transitions belong to
 * subsequent application layers.
 */
@Component
public final class CommandResultValidator {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final ObjectMapper objectMapper;

    public CommandResultValidator(
            ObjectMapper objectMapper
    ) {

        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "Object mapper is required"
        );
    }

    // ========================================================
    // B. Public validation entry point
    // ========================================================

    public void validate(
            CommandType commandType,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                commandType,
                "Command type is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        JsonNode result = request.result();

        validateResultSize(result);

        switch (commandType) {

            case NO_OP -> validateNoOpResult(
                    request.status(),
                    result
            );

            case WORKLOAD_START, WORKLOAD_STOP, WORKLOAD_RESTART ->
                    validateWorkloadResult(
                            commandType,
                            request.status(),
                            result
                    );
        }
    }

    // ========================================================
    // C. Serialized result size validation
    // ========================================================

    private void validateResultSize(
            JsonNode result
    ) {

        // Null is permitted by the generic request
        // contract for definitive failed execution.

        if (result == null) {

            return;
        }

        if (!result.isObject()) {

            throw new CommandResultValidationException(
                    "Execution result must be a JSON object"
            );
        }

        byte[] serializedResult;

        try {

            serializedResult = objectMapper
                    .writer()
                    .without(
                            com.fasterxml.jackson.databind
                                    .SerializationFeature.INDENT_OUTPUT
                    )
                    .writeValueAsBytes(result);

        } catch (JsonProcessingException exception) {

            // Do not expose the original exception because
            // it may contain sensitive result information.

            throw new IllegalArgumentException(
                    "Execution result cannot be serialized"
            );
        }

        if (!CommandLimits.isValidResultSize(
                serializedResult.length
        )) {

            throw new CommandResultValidationException(
                    "Execution result exceeds maximum size"
            );
        }
    }

    // ========================================================
    // D. NO_OP-specific result validation
    // ========================================================

    private static void validateNoOpResult(
            CommandAttemptStatus status,
            JsonNode result
    ) {

        switch (status) {

            case SUCCEEDED ->
                    validateSuccessfulNoOpResult(result);

            case FAILED ->
                    validateFailedNoOpResult(result);

            default -> throw new IllegalArgumentException(
                    "Unsupported NO_OP result status"
            );
        }
    }

    // ========================================================
    // E. Successful NO_OP result
    // ========================================================

    private static void validateSuccessfulNoOpResult(
            JsonNode result
    ) {

        if (result == null || !result.isObject()) {

            throw new CommandResultValidationException(
                    "Successful NO_OP requires a result object"
            );
        }

        if (result.size() != 1
                || !result.has("acknowledged")) {

            throw new CommandResultValidationException(
                    "NO_OP result contains invalid fields"
            );
        }

        JsonNode acknowledged =
                result.get("acknowledged");

        if (!acknowledged.isBoolean()) {

            throw new CommandResultValidationException(
                    "NO_OP acknowledgement must be a boolean"
            );
        }

        if (!acknowledged.booleanValue()) {

            throw new CommandResultValidationException(
                    "NO_OP acknowledgement must be true"
            );
        }
    }

    // ========================================================
    // F. Failed NO_OP result
    // ========================================================

    private static void validateFailedNoOpResult(
            JsonNode result
    ) {

        if (result != null) {

            throw new CommandResultValidationException(
                    "Failed NO_OP cannot contain a result object"
            );
        }
    }

    // ========================================================
    // G. Workload results
    // ========================================================

    /**
     * A successful result must state what the Agent observed.
     * A stop is successful only if the container is not running,
     * because its resources are released afterwards.
     */
    private void validateWorkloadResult(
            CommandType commandType,
            CommandAttemptStatus status,
            JsonNode result
    ) {

        if (status != CommandAttemptStatus.SUCCEEDED) {

            if (result != null) {

                throw new CommandResultValidationException(
                        "Failed command cannot contain a result object"
                );
            }

            return;
        }

        if (result == null) {

            throw new CommandResultValidationException(
                    "Successful workload command requires a result"
            );
        }

        boolean running;

        try {

            running = objectMapper
                    .treeToValue(result, WorkloadCommandResult.class)
                    .state() == WorkloadState.RUNNING;

        } catch (JsonProcessingException exception) {

            throw new CommandResultValidationException(
                    "Workload command result is invalid"
            );
        }

        if (running != (commandType != CommandType.WORKLOAD_STOP)) {

            throw new CommandResultValidationException(
                    "Observed state contradicts the command result"
            );
        }
    }
}
