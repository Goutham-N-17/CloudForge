package com.cloudforge.controlplane.command.dto;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import java.time.Instant;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable statistics for one background recovery cycle.
 */
public record CommandRecoveryCycleResult(

        Instant cycleStartedAt,

        int leaseCandidates,

        int pendingCandidates,

        int leaseBatches,

        int pendingBatches,

        int processingFailures,

        int discoveryFailures,

        Map<CommandRecoveryOutcome, Integer> outcomes

) {

    public CommandRecoveryCycleResult {

        Objects.requireNonNull(cycleStartedAt);

        outcomes = Map.copyOf(
                Objects.requireNonNull(outcomes)
        );

        if (leaseCandidates < 0
                || pendingCandidates < 0
                || leaseBatches < 0
                || pendingBatches < 0
                || processingFailures < 0
                || discoveryFailures < 0) {

            throw new IllegalArgumentException(
                    "Recovery statistics cannot be negative"
            );
        }

        if (outcomes.values().stream()
                .anyMatch(count -> count < 0)) {

            throw new IllegalArgumentException(
                    "Recovery outcome counts cannot be negative"
            );
        }

        long successfulInvocations = outcomes.values()
                .stream()
                .mapToLong(Integer::longValue)
                .sum();

        if (successfulInvocations + processingFailures
                != (long) leaseCandidates + pendingCandidates) {

            throw new IllegalArgumentException(
                    "Recovery candidate accounting mismatch"
            );
        }
    }

    public int totalCandidates() {

        return leaseCandidates + pendingCandidates;
    }

    public int count(CommandRecoveryOutcome outcome) {

        return outcomes.getOrDefault(
                Objects.requireNonNull(outcome),
                0
        );
    }

    public int stateChanges() {

        return outcomes.entrySet()
                .stream()
                .filter(entry ->
                        entry.getKey().isStateChanged()
                )
                .mapToInt(Map.Entry::getValue)
                .sum();
    }

    public boolean hasFailures() {

        return processingFailures > 0
                || discoveryFailures > 0;
    }
}