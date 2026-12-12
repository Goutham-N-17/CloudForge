package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

/**
 * Public application service for authenticated command
 * result reporting.
 *
 * <p>This facade must execute outside an existing database
 * transaction. The dedicated transaction component owns
 * the complete authentication, authorization, locking
 * and persistence lifecycle.</p>
 *
 * <p>Each invocation delegates to exactly one result
 * reporting transaction. The facade does not perform
 * automatic retries.</p>
 *
 * <p>An acknowledgement is returned only after the
 * delegated transaction completes successfully.</p>
 */
@Service
public class CommandResultService {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandResultTransaction resultTransaction;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandResultService(
            CommandResultTransaction resultTransaction
    ) {

        this.resultTransaction =
                Objects.requireNonNull(
                        resultTransaction,
                        "Command result transaction is required"
                );
    }

    // ========================================================
    // C. Public result reporting operation
    // ========================================================

    /**
     * Reports the execution result of a command attempt.
     *
     * <p>A valid first-time submission persists the execution
     * result. An identical authorized replay returns the
     * original persisted acknowledgement.</p>
     *
     * <p>Authentication, authorization, lifecycle validation
     * and persistence exceptions propagate to the caller.</p>
     *
     * @param nodeId submitting node identifier
     * @param commandId reported command identifier
     * @param rawCredential presented node credential
     * @param request execution result submission
     * @return committed command result acknowledgement
     */
    @Transactional(
            propagation = Propagation.NEVER
    )
    public CommandResultResponse reportResult(
            UUID nodeId,
            UUID commandId,
            String rawCredential,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                commandId,
                "Command ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        return resultTransaction.reportResult(
                nodeId,
                commandId,
                rawCredential,
                request
        );
    }
}