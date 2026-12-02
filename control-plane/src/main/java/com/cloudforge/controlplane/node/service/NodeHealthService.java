
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.UUID;


@Service
public class NodeHealthService {

    private final NodeRepository nodeRepository;

    private final NodeHealthPolicy nodeHealthPolicy;

    private final Clock clock;


    @PersistenceContext
    private EntityManager entityManager;


    public NodeHealthService(
            NodeRepository nodeRepository,
            NodeHealthPolicy nodeHealthPolicy,
            Clock clock
    ) {

        this.nodeRepository =
                Objects.requireNonNull(nodeRepository);

        this.nodeHealthPolicy =
                Objects.requireNonNull(nodeHealthPolicy);

        this.clock =
                Objects.requireNonNull(clock);
    }


    public enum EvaluationResult {

        NODE_NOT_FOUND,

        UNCHANGED,

        MARKED_SUSPECT,

        MARKED_UNREACHABLE
    }


    @Transactional(
            propagation = Propagation.REQUIRES_NEW
    )
    public EvaluationResult evaluateNode(
            UUID nodeId
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Node node = nodeRepository.findById(nodeId)
                .orElse(null);

        if (node == null) {

            return EvaluationResult.NODE_NOT_FOUND;
        }

        try {

            entityManager.refresh(
                    node,
                    LockModeType.PESSIMISTIC_WRITE
            );

        } catch (EntityNotFoundException exception) {

            // The transaction may be marked rollback-only.
            // Allow the coordinator to handle the failure.

            throw exception;
        }

        if (!node.isAutomaticallyHealthManaged()) {

            return EvaluationResult.UNCHANGED;
        }

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        NodeStatus targetStatus =
                nodeHealthPolicy.evaluateTimeout(
                        node,
                        now
                );

        if (targetStatus == node.getStatus()) {

            return EvaluationResult.UNCHANGED;
        }

        EvaluationResult result = switch (targetStatus) {

            case SUSPECT -> {

                node.markSuspect(now);

                yield EvaluationResult.MARKED_SUSPECT;
            }

            case UNREACHABLE -> {

                node.markUnreachable(now);

                yield EvaluationResult.MARKED_UNREACHABLE;
            }

            default -> throw new IllegalStateException(
                    "Unsupported automatic health transition"
            );
        };

        entityManager.flush();

        return result;
    }
}
