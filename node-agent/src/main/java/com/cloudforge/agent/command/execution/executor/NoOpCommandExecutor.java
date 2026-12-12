package com.cloudforge.agent.command.execution.executor;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.command.execution.CommandExecutor;
import com.cloudforge.agent.command.execution.CommandPayloadValidator;

import com.cloudforge.agent.dto.AgentCommandAssignment;

import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Objects;

/**
 * Executes the side-effect-free CloudForge NO_OP command.
 *
 * NO_OP acknowledges a valid execution assignment without
 * modifying infrastructure, invoking external processes,
 * accessing Docker or performing network operations.
 *
 * Assignment identity and temporal eligibility must be
 * established by the execution orchestration layer.
 */
public final class NoOpCommandExecutor
        implements CommandExecutor {

    // ========================================================
    // A. Stable execution failure contract
    // ========================================================

    private static final String INVALID_PAYLOAD_ERROR_CODE =
            "INVALID_PAYLOAD";

    private static final String INVALID_PAYLOAD_ERROR_MESSAGE =
            "Command payload rejected";

    // ========================================================
    // B. Dependencies
    // ========================================================

    private final CommandPayloadValidator payloadValidator;

    // ========================================================
    // C. Constructor
    // ========================================================

    public NoOpCommandExecutor(
            CommandPayloadValidator payloadValidator
    ) {

        this.payloadValidator = Objects.requireNonNull(

                payloadValidator,

                "Command payload validator is required"
        );
    }

    // ========================================================
    // D. Supported command type
    // ========================================================

    @Override
    public CommandType commandType() {

        return CommandType.NO_OP;
    }

    // ========================================================
    // E. Command execution
    // ========================================================

    @Override
    public CommandExecutionOutcome execute(
            AgentCommandAssignment assignment
    ) throws InterruptedException {

        Objects.requireNonNull(

                assignment,

                "Command assignment is required"
        );

        ensureNotInterrupted();

        // Reject incorrect executor selection.

        if (assignment.commandType() != commandType()) {

            throw new IllegalArgumentException(
                    "Incompatible command type for NO_OP executor"
            );
        }

        // Independently validate the command payload
        // before constructing a successful outcome.

        try {

            payloadValidator.validate(assignment);

        } catch (IllegalArgumentException exception) {

            ensureNotInterrupted();

            // Do not propagate raw validation details
            // into the execution result.

            return CommandExecutionOutcome.failed(

                    INVALID_PAYLOAD_ERROR_CODE,

                    INVALID_PAYLOAD_ERROR_MESSAGE
            );
        }

        ensureNotInterrupted();

        // NO_OP performs no infrastructure modifications.
        //
        // Its successful result acknowledges that the
        // supported command payload was accepted.

        ObjectNode result =
                JsonNodeFactory.instance.objectNode();

        result.put(
                "acknowledged",
                true
        );

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(result);

        ensureNotInterrupted();

        return outcome;
    }

    // ========================================================
    // F. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "NO_OP command execution interrupted"
            );
        }
    }
}