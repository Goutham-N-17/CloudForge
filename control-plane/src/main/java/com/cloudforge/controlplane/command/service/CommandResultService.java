package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.monitoring.service.OperationalMetrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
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

    private static final Logger LOGGER = LoggerFactory.getLogger(
            CommandResultService.class
    );

    private final CommandResultTransaction resultTransaction;

    private final CommandRepository commandRepository;

    private final OperationalMetrics metrics;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandResultService(
            CommandResultTransaction resultTransaction,
            CommandRepository commandRepository,
            OperationalMetrics metrics
    ) {

        this.resultTransaction =
                Objects.requireNonNull(
                        resultTransaction,
                        "Command result transaction is required"
                );

        this.commandRepository =
                Objects.requireNonNull(
                        commandRepository,
                        "Command repository is required"
                );

        this.metrics =
                Objects.requireNonNull(
                        metrics,
                        "Operational metrics are required"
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

        CommandResultResponse response =
                resultTransaction.reportResult(
                        nodeId,
                        commandId,
                        rawCredential,
                        request
                );

        if (!response.idempotentReplay()) {
            record(response);
        }

        return response;
    }

    // ========================================================
    // D. Metrics
    // ========================================================

    /**
     * Counts a committed first-time result. The result is already
     * saved, so a failure to read the command loses only the sample.
     */
    private void record(CommandResultResponse response) {

        Optional<Command> command;

        try {
            command = commandRepository.findById(response.commandId());
        } catch (DataAccessException exception) {
            LOGGER.warn(
                    "Command result not counted: exception={}",
                    exception.getClass().getSimpleName()
            );
            return;
        }

        command.ifPresent(found -> metrics.commandCompleted(
                found.getCommandType(),
                response.attemptStatus(),
                Duration.between(
                        found.getCreatedAt(),
                        response.finishedAt()
                )
        ));
    }
}