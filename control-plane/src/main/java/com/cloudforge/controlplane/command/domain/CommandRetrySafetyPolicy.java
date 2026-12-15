package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandType;

import org.springframework.stereotype.Component;

/**
 * Classifies commands according to the safety of
 * repeating execution after an uncertain outcome.
 *
 * Unknown or unclassified command types must never
 * receive automatic retry authorization.
 *
 * This policy does not perform database operations,
 * lifecycle transitions or retry scheduling.
 */
@Component
public final class CommandRetrySafetyPolicy {

    /**
     * Returns the retry safety classification
     * for the supplied command type.
     *
     * NO_OP has no external workload side effects.
     *
     * Starting and stopping a workload ensure a state. The
     * Agent inspects the container first, so a repeated
     * command continues an interrupted one.
     *
     * A repeated restart would interrupt a container that
     * was already restarted.
     */
    public CommandRetrySafety classify(
            CommandType commandType
    ) {

        return switch (commandType) {

            case NO_OP, WORKLOAD_START, WORKLOAD_STOP ->
                    CommandRetrySafety.SAFE_TO_RETRY;

            case WORKLOAD_RESTART ->
                    CommandRetrySafety.REQUIRES_RECONCILIATION;

            case null ->
                    CommandRetrySafety.REQUIRES_RECONCILIATION;
        };
    }

    /**
     * Returns whether the command type permits
     * automatic retry after uncertain execution.
     *
     * This does not evaluate attempt budgets,
     * command deadlines or retry availability.
     */
    public boolean isSafeToRetry(
            CommandType commandType
    ) {

        return classify(commandType)
                .allowsAutomaticRetry();
    }
}