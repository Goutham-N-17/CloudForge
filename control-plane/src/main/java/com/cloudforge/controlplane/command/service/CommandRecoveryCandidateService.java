package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;

import org.springframework.data.domain.PageRequest;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Discovers bounded batches of command recovery candidates.
 *
 * Candidate discovery does not authorize lifecycle transitions.
 *
 * Every candidate must be independently locked and
 * revalidated by the recovery transaction.
 */
@Service
public class CommandRecoveryCandidateService {

    public static final int DEFAULT_BATCH_SIZE = 100;

    public static final int MIN_BATCH_SIZE = 1;

    public static final int MAX_BATCH_SIZE = 1000;

    private final CommandRepository commandRepository;

    private final CommandAttemptRepository attemptRepository;

    public CommandRecoveryCandidateService(
            CommandRepository commandRepository,
            CommandAttemptRepository attemptRepository
    ) {

        this.commandRepository =
                Objects.requireNonNull(commandRepository);

        this.attemptRepository =
                Objects.requireNonNull(attemptRepository);
    }

    // ========================================================
    // A. Expired execution lease candidates
    // ========================================================

    @Transactional(readOnly = true)
    public List<UUID> findExpiredLeaseCandidates(
            Instant cutoff,
            int batchSize
    ) {

        Instant normalizedCutoff =
                normalizeCutoff(cutoff);

        PageRequest pageRequest =
                createPageRequest(batchSize);

        return List.copyOf(
                attemptRepository.findExpiredLeaseCandidateIds(
                        CommandAttemptStatus.CLAIMED,
                        normalizedCutoff,
                        pageRequest
                )
        );
    }

    // ========================================================
    // B. Expired pending command candidates
    // ========================================================

    @Transactional(readOnly = true)
    public List<UUID> findExpiredPendingCommandCandidates(
            Instant cutoff,
            int batchSize
    ) {

        Instant normalizedCutoff =
                normalizeCutoff(cutoff);

        PageRequest pageRequest =
                createPageRequest(batchSize);

        return List.copyOf(
                commandRepository.findExpiredCommandCandidateIds(
                        CommandStatus.PENDING,
                        normalizedCutoff,
                        pageRequest
                )
        );
    }

    // ========================================================
    // C. Internal validation
    // ========================================================

    private static Instant normalizeCutoff(
            Instant cutoff
    ) {

        return Objects.requireNonNull(
                cutoff,
                "Recovery cutoff is required"
        ).truncatedTo(ChronoUnit.MICROS);
    }

    private static PageRequest createPageRequest(
            int batchSize
    ) {

        if (batchSize < MIN_BATCH_SIZE
                || batchSize > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "Invalid recovery batch size"
            );
        }

        return PageRequest.of(
                0,
                batchSize
        );
    }

        // ========================================================
    // Keyset-based recovery candidate discovery
    // ========================================================

    @Transactional(readOnly = true)
    public List<CommandRecoveryCandidate> findExpiredLeasePage(
            Instant cutoff,
            int batchSize,
            CommandRecoveryCandidate cursor
    ) {

        Instant normalizedCutoff =
                validatePageRequest(
                        cutoff,
                        batchSize,
                        cursor
                );

        var page = PageRequest.of(0, batchSize);

        if (cursor == null) {

            return List.copyOf(
                    attemptRepository.findFirstExpiredLeasePage(
                            CommandAttemptStatus.CLAIMED,
                            normalizedCutoff,
                            page
                    )
            );
        }

        return List.copyOf(
                attemptRepository.findNextExpiredLeasePage(
                        CommandAttemptStatus.CLAIMED,
                        normalizedCutoff,
                        cursor.deadline(),
                        cursor.id(),
                        page
                )
        );
    }

    @Transactional(readOnly = true)
    public List<CommandRecoveryCandidate> findExpiredPendingPage(
            Instant cutoff,
            int batchSize,
            CommandRecoveryCandidate cursor
    ) {

        Instant normalizedCutoff =
                validatePageRequest(
                        cutoff,
                        batchSize,
                        cursor
                );

        var page = PageRequest.of(0, batchSize);

        if (cursor == null) {

            return List.copyOf(
                    commandRepository.findFirstExpiredCommandPage(
                            CommandStatus.PENDING,
                            normalizedCutoff,
                            page
                    )
            );
        }

        return List.copyOf(
                commandRepository.findNextExpiredCommandPage(
                        CommandStatus.PENDING,
                        normalizedCutoff,
                        cursor.deadline(),
                        cursor.id(),
                        page
                )
        );
    }

    private Instant validatePageRequest(
            Instant cutoff,
            int batchSize,
            CommandRecoveryCandidate cursor
    ) {

        Instant normalizedCutoff =
                Objects.requireNonNull(
                        cutoff,
                        "Recovery cutoff is required"
                ).truncatedTo(ChronoUnit.MICROS);

        if (batchSize < 1 || batchSize > 1000) {

            throw new IllegalArgumentException(
                    "Recovery batch size must be between 1 and 1000"
            );
        }

        if (cursor != null
                && cursor.deadline().isAfter(normalizedCutoff)) {

            throw new IllegalArgumentException(
                    "Recovery cursor is beyond the cutoff"
            );
        }

        return normalizedCutoff;
    }
}