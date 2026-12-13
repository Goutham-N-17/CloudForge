package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandRecoveryContext;
import com.cloudforge.controlplane.command.domain.CommandRecoveryLockResult;

import com.cloudforge.controlplane.command.dto.CommandRecoveryOwnership;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Acquires and validates the entities required
 * for transactional execution lease recovery.
 *
 * Lock ordering:
 *
 * 1. Node
 * 2. Command
 * 3. Command attempt
 *
 * This component must execute inside an existing
 * transaction and does not modify lifecycle state.
 */
@Service
public class CommandRecoveryLocker {

    private final NodeRepository nodeRepository;

    private final CommandRepository commandRepository;

    private final CommandAttemptRepository attemptRepository;

    private final EntityManager entityManager;

    private final Clock clock;

    public CommandRecoveryLocker(

            NodeRepository nodeRepository,

            CommandRepository commandRepository,

            CommandAttemptRepository attemptRepository,

            EntityManager entityManager,

            Clock clock

    ) {

        this.nodeRepository =
                Objects.requireNonNull(nodeRepository);

        this.commandRepository =
                Objects.requireNonNull(commandRepository);

        this.attemptRepository =
                Objects.requireNonNull(attemptRepository);

        this.entityManager =
                Objects.requireNonNull(entityManager);

        this.clock =
                Objects.requireNonNull(clock);
    }

    // ========================================================
    // A. Transactional recovery preparation
    // ========================================================

    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public CommandRecoveryLockResult lockExpiredAttempt(
            UUID attemptId
    ) {

        Objects.requireNonNull(
                attemptId,
                "Recovery attempt ID is required"
        );

        // 1. Resolve ownership without acquiring row locks.

        Optional<CommandRecoveryOwnership> resolved =
                attemptRepository.findRecoveryOwnership(
                        attemptId
                );

        if (resolved.isEmpty()) {

            return CommandRecoveryLockResult.notFound();
        }

        CommandRecoveryOwnership ownership = resolved.get();

        if (!attemptId.equals(ownership.attemptId())) {

            throw new IllegalStateException(
                    "Resolved recovery attempt identity mismatch"
            );
        }

        // 2. Acquire node lock.

        Optional<Node> lockedNode =
                nodeRepository.findByIdForUpdate(
                        ownership.nodeId()
                );

        if (lockedNode.isEmpty()) {

            return CommandRecoveryLockResult.notFound();
        }

        Node node = lockedNode.get();

        entityManager.refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        // 3. Acquire command lock.

        Optional<Command> lockedCommand =
                commandRepository.findByIdForUpdate(
                        ownership.commandId()
                );

        if (lockedCommand.isEmpty()) {

            return CommandRecoveryLockResult.notFound();
        }

        Command command = lockedCommand.get();

        entityManager.refresh(
                command,
                LockModeType.PESSIMISTIC_WRITE
        );

        // 4. Revalidate command ownership.

        if (!ownership.nodeId().equals(node.getId())
                || !ownership.commandId().equals(command.getId())
                || !node.getId().equals(command.getNodeId())) {

            throw new IllegalStateException(
                    "Recovery command ownership mismatch"
            );
        }

        // 5. Acquire attempt lock.

        Optional<CommandAttempt> lockedAttempt =
                attemptRepository.findByIdAndCommandIdForUpdate(
                        attemptId,
                        command.getId()
                );

        if (lockedAttempt.isEmpty()) {

            return CommandRecoveryLockResult.notFound();
        }

        CommandAttempt attempt = lockedAttempt.get();

        entityManager.refresh(
                attempt,
                LockModeType.PESSIMISTIC_WRITE
        );

        // 6. Revalidate attempt ownership.

        if (!attemptId.equals(attempt.getId())
                || !command.getId().equals(
                        attempt.getCommandId()
                )) {

            throw new IllegalStateException(
                    "Recovery attempt ownership mismatch"
            );
        }

        // 7. Ignore candidates already processed.

        if (command.getStatus() != CommandStatus.CLAIMED
                || attempt.getStatus()
                        != CommandAttemptStatus.CLAIMED) {

            return CommandRecoveryLockResult.unchanged();
        }

        // 8. Validate active attempt consistency.

        validateActiveAttempt(command, attempt);

        // 9. Obtain authoritative time after locking.

        Instant recoveryTime = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        validateRecoveryTime(
                command,
                attempt,
                recoveryTime
        );

        // 10. Revalidate lease expiration.

        if (!attempt.isLeaseExpiredAt(recoveryTime)) {

            return CommandRecoveryLockResult.unchanged();
        }

        // 11. Return managed entities under held locks.

        return CommandRecoveryLockResult.ready(

                new CommandRecoveryContext(
                        node,
                        command,
                        attempt,
                        recoveryTime
                )
        );
    }

    // ========================================================
    // B. Active attempt invariants
    // ========================================================

    private static void validateActiveAttempt(

            Command command,

            CommandAttempt attempt

    ) {

        if (command.getAttemptCount()
                != attempt.getAttemptNumber()) {

            throw new IllegalStateException(
                    "Active recovery attempt is not current"
            );
        }

        if (attempt.getClaimedAt().isBefore(
                command.getAvailableAt()
        )) {

            throw new IllegalStateException(
                    "Attempt claim precedes command availability"
            );
        }

        if (attempt.getLeaseExpiresAt().isAfter(
                command.getExpiresAt()
        )) {

            throw new IllegalStateException(
                    "Attempt lease exceeds command deadline"
            );
        }
    }

    // ========================================================
    // C. Authoritative timestamp validation
    // ========================================================

    private static void validateRecoveryTime(

            Command command,

            CommandAttempt attempt,

            Instant recoveryTime

    ) {

        if (recoveryTime.isBefore(command.getUpdatedAt())
                || recoveryTime.isBefore(attempt.getUpdatedAt())
                || recoveryTime.isBefore(attempt.getClaimedAt())) {

            throw new IllegalStateException(
                    "Server time precedes recovery entity state"
            );
        }
    }
}