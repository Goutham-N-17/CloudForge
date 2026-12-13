package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;
import com.cloudforge.controlplane.command.dto.CommandRecoveryCycleResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import java.util.function.Function;

/**
 * Executes bounded recovery cycles.
 *
 * This engine deliberately does not own a database transaction.
 * Every candidate is processed by an independent transactional
 * service.
 *
 * Separate scan state is maintained for expired leases
 * and expired pending commands.
 */
@Service
public class CommandRecoveryEngine {

    private static final Logger log =
            LoggerFactory.getLogger(
                    CommandRecoveryEngine.class
            );

    private final CommandRecoveryCandidateService candidateService;

    private final CommandRecoveryTransaction recoveryTransaction;

    private final PendingCommandExpirationTransaction expirationTransaction;

    private final CommandRecoveryProperties properties;

    private final Clock clock;

    private final ScanState leaseScan =
            new ScanState();

    private final ScanState pendingScan =
            new ScanState();

    public CommandRecoveryEngine(

            CommandRecoveryCandidateService candidateService,

            CommandRecoveryTransaction recoveryTransaction,

            PendingCommandExpirationTransaction expirationTransaction,

            CommandRecoveryProperties properties,

            Clock clock

    ) {

        this.candidateService =
                Objects.requireNonNull(candidateService);

        this.recoveryTransaction =
                Objects.requireNonNull(recoveryTransaction);

        this.expirationTransaction =
                Objects.requireNonNull(expirationTransaction);

        this.properties =
                Objects.requireNonNull(properties);

        this.clock =
                Objects.requireNonNull(clock);
    }

    // ========================================================
    // A. Recovery cycle
    // ========================================================

    public synchronized CommandRecoveryCycleResult runOnce() {

        Instant cycleTime = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        var statistics = new CycleStatistics();

        if (!properties.isEnabled()) {

            return statistics.toResult(cycleTime);
        }

        int batchSize = properties.getBatchSize();

        int maxBatches =
                properties.getMaxBatchesPerCycle();

        processScan(

                "expired-lease",

                leaseScan,

                cycleTime,

                batchSize,

                maxBatches,

                candidateService::findExpiredLeasePage,

                recoveryTransaction::recoverExpiredLease,

                statistics,

                true
        );

        processScan(

                "expired-pending",

                pendingScan,

                cycleTime,

                batchSize,

                maxBatches,

                candidateService::findExpiredPendingPage,

                expirationTransaction::expirePendingCommand,

                statistics,

                false
        );

        CommandRecoveryCycleResult result =
                statistics.toResult(cycleTime);

        if (result.totalCandidates() > 0
                || result.hasFailures()) {

            log.info(
                    """
                    Command recovery cycle: leases={}, pending={}, \
                    changed={}, processingFailures={}, \
                    discoveryFailures={}, outcomes={}\
                    """,

                    result.leaseCandidates(),

                    result.pendingCandidates(),

                    result.stateChanges(),

                    result.processingFailures(),

                    result.discoveryFailures(),

                    result.outcomes()
            );
        }

        return result;
    }

    // ========================================================
    // B. Bounded keyset scan
    // ========================================================

    private void processScan(

            String category,

            ScanState state,

            Instant cycleTime,

            int batchSize,

            int maxBatches,

            CandidatePageLoader pageLoader,

            Function<UUID, CommandRecoveryOutcome> processor,

            CycleStatistics statistics,

            boolean leaseCategory

    ) {

        // Retain a fixed cutoff across bounded cycles.
        // Reset if the server clock moves backward.

        if (state.cutoff == null
                || cycleTime.isBefore(state.cutoff)) {

            state.reset();

            state.cutoff = cycleTime;
        }

        for (int batch = 0;
             batch < maxBatches;
             batch++) {

            List<CommandRecoveryCandidate> candidates;

            try {

                candidates = Objects.requireNonNull(
                        pageLoader.load(
                                state.cutoff,
                                batchSize,
                                state.cursor
                        )
                );

                if (candidates.size() > batchSize) {

                    throw new IllegalStateException(
                            "Recovery page exceeds batch size"
                    );
                }

            } catch (RuntimeException exception) {

                statistics.discoveryFailures++;

                log.warn(
                        """
                        Recovery candidate discovery failed: \
                        category={}, exception={}\
                        """,
                        category,
                        exception.getClass().getSimpleName()
                );

                // Preserve scan state for a later invocation.

                return;
            }

            if (leaseCategory) {

                statistics.leaseBatches++;

            } else {

                statistics.pendingBatches++;
            }

            if (candidates.isEmpty()) {

                state.reset();

                return;
            }

            for (CommandRecoveryCandidate candidate
                    : candidates) {

                if (leaseCategory) {

                    statistics.leaseCandidates++;

                } else {

                    statistics.pendingCandidates++;
                }

                processCandidate(
                        category,
                        candidate,
                        processor,
                        statistics
                );

                // Advance even when processing fails.
                // Failed candidates are revisited after
                // the current scan finishes.

                state.cursor = candidate;
            }

            if (candidates.size() < batchSize) {

                state.reset();

                return;
            }
        }

        // Batch limit reached.
        // Preserve cutoff and cursor for the next cycle.
    }

    // ========================================================
    // C. Candidate failure isolation
    // ========================================================

    private void processCandidate(

            String category,

            CommandRecoveryCandidate candidate,

            Function<UUID, CommandRecoveryOutcome> processor,

            CycleStatistics statistics

    ) {

        try {

            CommandRecoveryOutcome outcome =
                    Objects.requireNonNull(
                            processor.apply(candidate.id())
                    );

            statistics.outcomes.merge(
                    outcome,
                    1,
                    Integer::sum
            );

        } catch (RuntimeException exception) {

            statistics.processingFailures++;

            log.warn(
                    """
                    Command recovery candidate failed: \
                    category={}, candidateId={}, exception={}\
                    """,

                    category,

                    candidate.id(),

                    exception.getClass().getSimpleName()
            );
        }
    }

    // ========================================================
    // D. Internal page loader contract
    // ========================================================

    @FunctionalInterface
    private interface CandidatePageLoader {

        List<CommandRecoveryCandidate> load(

                Instant cutoff,

                int batchSize,

                CommandRecoveryCandidate cursor
        );
    }

    // ========================================================
    // E. Scan state retained between cycles
    // ========================================================

    private static final class ScanState {

        private Instant cutoff;

        private CommandRecoveryCandidate cursor;

        private void reset() {

            cutoff = null;

            cursor = null;
        }
    }

    // ========================================================
    // F. Mutable internal statistics accumulator
    // ========================================================

    private static final class CycleStatistics {

        private int leaseCandidates;

        private int pendingCandidates;

        private int leaseBatches;

        private int pendingBatches;

        private int processingFailures;

        private int discoveryFailures;

        private final EnumMap<
                CommandRecoveryOutcome,
                Integer
        > outcomes = new EnumMap<>(
                CommandRecoveryOutcome.class
        );

        private CommandRecoveryCycleResult toResult(
                Instant cycleTime
        ) {

            return new CommandRecoveryCycleResult(

                    cycleTime,

                    leaseCandidates,

                    pendingCandidates,

                    leaseBatches,

                    pendingBatches,

                    processingFailures,

                    discoveryFailures,

                    outcomes
            );
        }
    }
}