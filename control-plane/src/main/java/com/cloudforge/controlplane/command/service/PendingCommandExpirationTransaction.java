package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Performs atomic expiration of pending commands
 * whose execution deadlines have been reached.
 *
 * Lock ordering:
 *
 * 1. Node
 * 2. Command
 *
 * Claimed commands are handled separately by
 * execution lease recovery.
 */
@Service
public class PendingCommandExpirationTransaction {

    private final NodeRepository nodeRepository;

    private final CommandRepository commandRepository;

    private final CommandLifecycleCoordinator lifecycleCoordinator;

    private final EntityManager entityManager;

    private final Clock clock;

    public PendingCommandExpirationTransaction(
            NodeRepository nodeRepository,
            CommandRepository commandRepository,
            CommandLifecycleCoordinator lifecycleCoordinator,
            EntityManager entityManager,
            Clock clock
    ) {

        this.nodeRepository =
                Objects.requireNonNull(nodeRepository);

        this.commandRepository =
                Objects.requireNonNull(commandRepository);

        this.lifecycleCoordinator =
                Objects.requireNonNull(lifecycleCoordinator);

        this.entityManager =
                Objects.requireNonNull(entityManager);

        this.clock =
                Objects.requireNonNull(clock);
    }

    /**
     * Expires one pending command inside an independent
     * database transaction.
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public CommandRecoveryOutcome expirePendingCommand(
            UUID commandId
    ) {

        Objects.requireNonNull(
                commandId,
                "Pending command ID is required"
        );

        // 1. Resolve ownership without row locks.

        Optional<UUID> resolvedNodeId =
                commandRepository.findNodeIdByCommandId(
                        commandId
                );

        if (resolvedNodeId.isEmpty()) {

            return CommandRecoveryOutcome.NOT_FOUND;
        }

        UUID nodeId = resolvedNodeId.get();

        // 2. Acquire node lock.

        Optional<Node> lockedNode =
                nodeRepository.findByIdForUpdate(
                        nodeId
                );

        if (lockedNode.isEmpty()) {

            return CommandRecoveryOutcome.NOT_FOUND;
        }

        Node node = lockedNode.get();

        entityManager.refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        if (!nodeId.equals(node.getId())) {

            throw new IllegalStateException(
                    "Pending expiration node identity mismatch"
            );
        }

        // 3. Acquire command lock.

        Optional<Command> lockedCommand =
                commandRepository.findByIdForUpdate(
                        commandId
                );

        if (lockedCommand.isEmpty()) {

            return CommandRecoveryOutcome.NOT_FOUND;
        }

        Command command = lockedCommand.get();

        entityManager.refresh(
                command,
                LockModeType.PESSIMISTIC_WRITE
        );

        // 4. Revalidate command ownership.

        if (!commandId.equals(command.getId())
                || !nodeId.equals(command.getNodeId())) {

            throw new IllegalStateException(
                    "Pending expiration ownership mismatch"
            );
        }

        // 5. Ignore stale or already processed candidates.

        if (command.getStatus()
                != CommandStatus.PENDING) {

            return CommandRecoveryOutcome.UNCHANGED;
        }

        // 6. Obtain authoritative time after locking.

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        if (now.isBefore(command.getUpdatedAt())) {

            throw new IllegalStateException(
                    "Server time precedes command state"
            );
        }

        // 7. Revalidate the actual command deadline.

        if (!command.isExpiredAt(now)) {

            return CommandRecoveryOutcome.UNCHANGED;
        }

        // 8. Apply the existing lifecycle transition.

        lifecycleCoordinator.expirePending(
                command,
                now
        );

        // 9. Persist the final command state.

        entityManager.flush();

        return CommandRecoveryOutcome.COMMAND_EXPIRED;
    }
}