package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import java.util.Objects;
import java.util.Optional;

/**
 * Represents the result of one completed processing cycle.
 *
 * An idle cycle contains no acknowledgement.
 *
 * A completed execution cycle contains the acknowledgement
 * returned by the Control Plane.
 */
public record CommandProcessingResult(

        CommandProcessingStatus status,

        AgentCommandResultResponse acknowledgement

) {

    public CommandProcessingResult {

        Objects.requireNonNull(
                status,
                "Command processing status is required"
        );

        switch (status) {

            case IDLE -> {

                if (acknowledgement != null) {

                    throw new IllegalArgumentException(
                            "Idle processing cannot contain an acknowledgement"
                    );
                }
            }

            case SUCCEEDED -> {

                if (acknowledgement == null

                        || !acknowledgement.isSucceeded()) {

                    throw new IllegalArgumentException(
                            "Successful processing requires a successful acknowledgement"
                    );
                }
            }

            case FAILED -> {

                if (acknowledgement == null

                        || !acknowledgement.isFailed()) {

                    throw new IllegalArgumentException(
                            "Failed processing requires a failed acknowledgement"
                    );
                }
            }
        }
    }

    public static CommandProcessingResult idle() {

        return new CommandProcessingResult(

                CommandProcessingStatus.IDLE,

                null
        );
    }

    public static CommandProcessingResult acknowledged(
            AgentCommandResultResponse acknowledgement
    ) {

        Objects.requireNonNull(
                acknowledgement,
                "Command result acknowledgement is required"
        );

        CommandProcessingStatus status =

                acknowledgement.isSucceeded()

                        ? CommandProcessingStatus.SUCCEEDED

                        : CommandProcessingStatus.FAILED;

        return new CommandProcessingResult(
                status,
                acknowledgement
        );
    }

    public boolean isIdle() {

        return status == CommandProcessingStatus.IDLE;
    }

    public boolean isCompleted() {

        return status != CommandProcessingStatus.IDLE;
    }

    public Optional<AgentCommandResultResponse>
            acknowledgementOptional() {

        return Optional.ofNullable(
                acknowledgement
        );
    }
}