package com.cloudforge.agent.dto;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.agent.security.SecretFormatValidator;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.Objects;
import java.util.UUID;

/**
 * Represents a definitive execution result submitted
 * by the Node Agent to the Control Plane.
 *
 * The request combines execution attempt identity,
 * lease ownership information and the execution outcome.
 *
 * Authentication, transport and remote lease validation
 * belong to subsequent application layers.
 */
public record AgentCommandResultRequest(
        UUID attemptId,
        long registrationEpoch,
        String leaseToken,
        CommandAttemptStatus status,
        JsonNode result,
        String errorCode,
        String errorMessage
) {

    // ========================================================
    // A. Shared JSON serialization configuration
    // ========================================================

    private static final ObjectWriter RESULT_WRITER =
            AgentJson.createMapper()
                    .writer()
                    .without(SerializationFeature.INDENT_OUTPUT);

    // ========================================================
    // B. Canonical constructor
    // ========================================================

    public AgentCommandResultRequest {

        Objects.requireNonNull(
                attemptId,
                "Command attempt ID is required"
        );

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        SecretFormatValidator.requireValid(leaseToken);

        // Reuse the existing execution outcome contract.
        //
        // This validates status-dependent fields,
        // result structure, error text and Unicode.

        CommandExecutionOutcome validatedOutcome =
                new CommandExecutionOutcome(
                        status,
                        result,
                        errorCode,
                        errorMessage
                );

        // The outcome accessor provides a defensive copy.

        result = validatedOutcome.result();

        validateResultSize(result);
    }

    // ========================================================
    // C. Factory method
    // ========================================================

    /**
     * Constructs a result request using the original
     * command assignment and its local execution outcome.
     *
     * The assignment supplies the attempt identity,
     * registration epoch and execution lease token.
     *
     * This method does not execute the command or
     * establish whether its remote lease remains valid.
     */
    public static AgentCommandResultRequest from(
            AgentCommandAssignment assignment,
            CommandExecutionOutcome outcome
    ) {

        Objects.requireNonNull(
                assignment,
                "Command assignment is required"
        );

        Objects.requireNonNull(
                outcome,
                "Command execution outcome is required"
        );

        return new AgentCommandResultRequest(
                assignment.attemptId(),
                assignment.registrationEpoch(),
                assignment.leaseToken(),
                outcome.status(),
                outcome.result(),
                outcome.errorCode(),
                outcome.errorMessage()
        );
    }

    // ========================================================
    // D. Serialized result size validation
    // ========================================================

    private static void validateResultSize(JsonNode result) {

        if (result == null) {
            return;
        }

        byte[] serializedResult;

        try {

            serializedResult =
                    RESULT_WRITER.writeValueAsBytes(result);

        } catch (JsonProcessingException exception) {

            // Do not retain serialization exceptions
            // that may expose sensitive result contents.

            throw new IllegalArgumentException(
                    "Execution result cannot be serialized"
            );
        }

        if (!CommandLimits.isValidResultSize(
                serializedResult.length
        )) {
            throw new IllegalArgumentException(
                    "Execution result exceeds maximum size"
            );
        }
    }

    // ========================================================
    // E. Defensive result accessor
    // ========================================================

    @Override
    public JsonNode result() {

        return result == null
                ? null
                : result.deepCopy();
    }

    // ========================================================
    // F. Execution status helpers
    // ========================================================

    public boolean isSucceeded() {

        return status == CommandAttemptStatus.SUCCEEDED;
    }

    public boolean isFailed() {

        return status == CommandAttemptStatus.FAILED;
    }

    // ========================================================
    // G. Sanitized diagnostic representation
    // ========================================================

    @Override
    public String toString() {

        return "AgentCommandResultRequest["
                + "attemptId=" + attemptId
                + ", registrationEpoch=" + registrationEpoch
                + ", leaseToken=[REDACTED]"
                + ", status=" + status
                + ", result="
                + (result == null ? "null" : "[REDACTED]")
                + ", errorCode="
                + (errorCode == null ? "null" : "[REDACTED]")
                + ", errorMessage="
                + (errorMessage == null ? "null" : "[REDACTED]")
                + "]";
    }
}