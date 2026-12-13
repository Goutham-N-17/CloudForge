package com.cloudforge.controlplane.command.domain;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class CommandRecoveryOutcomeTest {

    // ========================================================
    // A. State-changing outcomes
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "LEASE_EXPIRED",
                    "RETRY_SCHEDULED",
                    "RETRY_EXHAUSTED",
                    "RETRY_DEADLINE_EXCEEDED",
                    "COMMAND_EXPIRED",
                    "RECONCILIATION_REQUIRED"
            }
    )
    void shouldIdentifyStateChangingOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertTrue(outcome.isStateChanged());

        assertFalse(outcome.isNoOp());
    }

    // ========================================================
    // B. Harmless no-operation outcomes
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "NOT_FOUND",
                    "UNCHANGED"
            }
    )
    void shouldIdentifyNoOperationOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertFalse(outcome.isStateChanged());

        assertTrue(outcome.isNoOp());
    }

    // ========================================================
    // C. Retry classification
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandRecoveryOutcome.class)
    void shouldIdentifyOnlyScheduledRetry(
            CommandRecoveryOutcome outcome
    ) {

        assertEquals(
                outcome == CommandRecoveryOutcome.RETRY_SCHEDULED,
                outcome.isRetryScheduled()
        );
    }

    // ========================================================
    // D. Terminal command outcomes
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "RETRY_EXHAUSTED",
                    "RETRY_DEADLINE_EXCEEDED",
                    "COMMAND_EXPIRED"
            }
    )
    void shouldIdentifyTerminalOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertTrue(outcome.isTerminalOutcome());

        assertTrue(outcome.isStateChanged());

        assertFalse(outcome.isRetryScheduled());
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "RETRY_EXHAUSTED",
                    "RETRY_DEADLINE_EXCEEDED",
                    "COMMAND_EXPIRED"
            },
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonTerminalOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertFalse(outcome.isTerminalOutcome());
    }

    // ========================================================
    // E. Reconciliation classification
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "LEASE_EXPIRED",
                    "RECONCILIATION_REQUIRED"
            }
    )
    void shouldIdentifyReconciliationOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertTrue(outcome.requiresReconciliation());

        assertTrue(outcome.isStateChanged());

        assertFalse(outcome.isTerminalOutcome());

        assertFalse(outcome.isRetryScheduled());
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "LEASE_EXPIRED",
                    "RECONCILIATION_REQUIRED"
            },
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonReconciliationOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        assertFalse(outcome.requiresReconciliation());
    }

    // ========================================================
    // F. Classification invariants
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandRecoveryOutcome.class)
    void shouldKeepStateChangeAndNoOpConsistent(
            CommandRecoveryOutcome outcome
    ) {

        assertEquals(
                !outcome.isStateChanged(),
                outcome.isNoOp()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandRecoveryOutcome.class)
    void shouldNeverClassifyMultipleIncompatibleOutcomes(
            CommandRecoveryOutcome outcome
    ) {

        int classifications = 0;

        if (outcome.isTerminalOutcome()) {
            classifications++;
        }

        if (outcome.isRetryScheduled()) {
            classifications++;
        }

        if (outcome.requiresReconciliation()) {
            classifications++;
        }

        if (outcome.isNoOp()) {
            classifications++;
        }

        assertEquals(1, classifications);
    }

    @Test
    void shouldNotTreatScheduledRetryAsTerminal() {

        assertFalse(
                CommandRecoveryOutcome.RETRY_SCHEDULED
                        .isTerminalOutcome()
        );
    }

    @Test
    void shouldNotTreatMissingCandidateAsRecoveryFailure() {

        CommandRecoveryOutcome outcome =
                CommandRecoveryOutcome.NOT_FOUND;

        assertTrue(outcome.isNoOp());

        assertFalse(outcome.isStateChanged());

        assertFalse(outcome.requiresReconciliation());

        assertFalse(outcome.isTerminalOutcome());
    }

    @Test
    void shouldExposeEightRecoveryOutcomes() {

        assertEquals(
                8,
                CommandRecoveryOutcome.values().length
        );
    }
}