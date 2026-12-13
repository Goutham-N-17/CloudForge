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
     * NO_OP has no external workload side effects
     * and can therefore be safely repeated.
     *
     * All other command types require explicit
     * classification before automatic retries
     * can be permitted.
     */
    public CommandRetrySafety classify(
            CommandType commandType
    ) {

        if (commandType == CommandType.NO_OP) {

            return CommandRetrySafety.SAFE_TO_RETRY;
        }

        return CommandRetrySafety.REQUIRES_RECONCILIATION;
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