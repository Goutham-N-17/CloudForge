
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException.Reason;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;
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

/**
 * Manages persistent Node Agent authentication credentials.
 *
 * Raw credentials are generated securely and are never
 * persisted in their original form.
 *
 * Credential lifecycle operations use database locking
 * to preserve the one-active-credential-per-node invariant.
 */
@Service
public class NodeCredentialService {

    private static final String ROTATION_REVOCATION_REASON = "Credential rotated";

    private static final int MAX_REVOCATION_REASON_LENGTH = 255;

    private final NodeRepository nodeRepository;

    private final NodeCredentialRepository credentialRepository;

    private final SecretGenerator secretGenerator;

    private final SecretHasher secretHasher;

    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;


    public NodeCredentialService(
            NodeRepository nodeRepository,
            NodeCredentialRepository credentialRepository,
            SecretGenerator secretGenerator,
            SecretHasher secretHasher,
            Clock clock
    ) {

        this.nodeRepository = nodeRepository;

        this.credentialRepository = credentialRepository;

        this.secretGenerator = secretGenerator;

        this.secretHasher = secretHasher;

        this.clock = clock;
    }


    // ==========================================
    // Initial credential issuance
    // ==========================================

    /**
     * Issues the initial authentication credential
     * during node registration.
     *
     * The caller must own the registration transaction
     * and must supply a persisted, managed node.
     *
     * The returned credential must not be delivered
     * externally before the surrounding transaction
     * successfully commits.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public IssuedNodeCredential issueInitialCredential(
            Node node
    ) {

        Objects.requireNonNull(
                node,
                "Node is required"
        );


        // Require a persisted and managed node.

        if (node.getId() == null
                || !entityManager.contains(node)) {

            throw new IllegalStateException(
                    "Node must be persisted and managed"
            );
        }


        // Serialize credential lifecycle operations
        // by acquiring the node's write lock.

        Node lockedNode =
                lockNode(node.getId());


        // Initial issuance is restricted to nodes
        // undergoing registration.

        if (lockedNode.getStatus()
                != NodeStatus.REGISTERING) {

            throw new CredentialConflictException(
                    Reason.NODE_NOT_ELIGIBLE
            );
        }


        // Reject duplicate active credentials.

        if (credentialRepository
                .existsByNode_IdAndRevokedAtIsNull(
                        lockedNode.getId()
                )) {

            throw new CredentialConflictException(
                    Reason.ACTIVE_CREDENTIAL_EXISTS
            );
        }


        // Initial issuance must not be used to bypass
        // an earlier credential revocation.

        if (credentialRepository.countByNode_Id(
                lockedNode.getId()
        ) > 0) {

            throw new CredentialConflictException(
                    Reason.NODE_NOT_ELIGIBLE
            );
        }


        Instant createdAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);


        if (createdAt.isBefore(
                lockedNode.getCreatedAt()
        )) {

            throw new CredentialConflictException(
                    Reason.INVALID_CREDENTIAL_TIMESTAMP
            );
        }


        return persistNewCredential(
                lockedNode,
                createdAt
        );
    }


    // ==========================================
    // Credential rotation
    // ==========================================

    /**
     * Atomically replaces a node's active credential.
     *
     * The previous credential is revoked and a new
     * credential is persisted in the same transaction.
     *
     * Any failure rolls back the complete rotation.
     */
    @Transactional
    public IssuedNodeCredential rotateCredential(
            UUID nodeId
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );


        // Always acquire the node lock first.

        Node lockedNode =
                lockNode(nodeId);


        // Disabled and removed nodes cannot receive
        // replacement authentication credentials.

        validateRotationEligibility(lockedNode);


        // Acquire and refresh the active credential.

        NodeCredential activeCredential =
                lockActiveCredential(nodeId);


        // Obtain the current time only after acquiring
        // both database locks.

        Instant rotatedAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);


        validateCredentialTimestamp(
                activeCredential,
                rotatedAt
        );


        if (rotatedAt.isBefore(
                lockedNode.getCreatedAt()
        )) {

            throw new CredentialConflictException(
                    Reason.INVALID_CREDENTIAL_TIMESTAMP
            );
        }


        // Revoke the old credential.

        activeCredential.revoke(
                ROTATION_REVOCATION_REASON,
                rotatedAt
        );


        // Flush the revocation before inserting the
        // replacement credential.
        //
        // This is required by the database's partial
        // unique index for active credentials.

        credentialRepository.flush();


        // Persist the replacement within the same
        // transaction.

        return persistNewCredential(
                lockedNode,
                rotatedAt
        );
    }


    // ==========================================
    // Credential revocation
    // ==========================================

    /**
     * Revokes a node's active authentication credential.
     *
     * Revocation is idempotent when the node exists
     * but has no active credential.
     *
     * Existing credential history is preserved.
     * No replacement credential is generated.
     */
    @Transactional
    public void revokeCredential(
            UUID nodeId,
            String reason
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        String normalizedReason =
                normalizeRevocationReason(reason);


        // Always acquire the node lock first.

        lockNode(nodeId);


        // Acquire the active credential lock, if one exists.

        NodeCredential activeCredential =
                credentialRepository
                        .findActiveByNodeIdForUpdate(nodeId)
                        .orElse(null);


        // No active credential means there is
        // nothing remaining to revoke.

        if (activeCredential == null) {
            return;
        }


        // Refresh the credential to obtain its
        // latest committed lifecycle state.

        entityManager.refresh(
                activeCredential,
                LockModeType.PESSIMISTIC_WRITE
        );


        if (!activeCredential.isActive()) {
            return;
        }


        // Read the current time after acquiring
        // the necessary database locks.

        Instant revokedAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);


        validateCredentialTimestamp(
                activeCredential,
                revokedAt
        );


        // Revoke the credential without deleting
        // its historical database record.

        activeCredential.revoke(
                normalizedReason,
                revokedAt
        );


        // Execute the database update within
        // the current transaction.

        credentialRepository.flush();
    }

    // ==========================================
    // Internal credential persistence
    // ==========================================

    /**
     * Generates and persists a new credential.
     *
     * The caller must establish the required transaction
     * and locking guarantees before invoking this method.
     */
    private IssuedNodeCredential persistNewCredential(
            Node node,
            Instant createdAt
    ) {

        String rawCredential =
                secretGenerator.generateSecret();

        String credentialHash =
                secretHasher.hash(rawCredential);


        NodeCredential credential =
                new NodeCredential(
                        node,
                        credentialHash,
                        createdAt
                );


        NodeCredential savedCredential =
                credentialRepository.saveAndFlush(
                        credential
                );


        return new IssuedNodeCredential(
                savedCredential.getId(),
                node.getId(),
                rawCredential,
                savedCredential.getCreatedAt()
        );
    }


    // ==========================================
    // Node locking
    // ==========================================

    /**
     * Acquires the node's pessimistic write lock
     * and refreshes its managed lifecycle state.
     */

    /**
     * Retrieves the managed node and refreshes its
     * current database state under a pessimistic
     * write lock.
     *
     * Direct refresh avoids upgrading the lock on
     * a potentially stale versioned entity before
     * refreshing its state.
     *
     * Callers must not have independent unflushed
     * modifications to the node.
     */
    private Node lockNode(UUID nodeId) {

        Node node =
                nodeRepository.findById(nodeId)
                        .orElseThrow(

                                () -> new CredentialConflictException(
                                        Reason.NODE_NOT_FOUND
                                )
                        );


        entityManager.refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );


        return node;
    }


    /**
     * Locks and refreshes the active credential.
     *
     * The caller must already hold the associated
     * node's pessimistic write lock.
     */
    private NodeCredential lockActiveCredential(
            UUID nodeId
    ) {

        NodeCredential credential =
                credentialRepository
                        .findActiveByNodeIdForUpdate(
                                nodeId
                        )
                        .orElseThrow(

                                () -> new CredentialConflictException(
                                        Reason.ACTIVE_CREDENTIAL_NOT_FOUND
                                )
                        );


        // Reload the latest state, including any
        // committed last-used timestamp updates.

        entityManager.refresh(
                credential,
                LockModeType.PESSIMISTIC_WRITE
        );


        if (!credential.isActive()) {

            throw new CredentialConflictException(
                    Reason.ACTIVE_CREDENTIAL_NOT_FOUND
            );
        }


        return credential;
    }

    /**
     * Rejects credential rotation for nodes that
     * cannot participate in normal authentication.
     */
    private void validateRotationEligibility(
            Node node
    ) {

        NodeStatus status =
                node.getStatus();

        if (status == NodeStatus.DISABLED
                || status == NodeStatus.REMOVED) {

            throw new CredentialConflictException(
                    Reason.NODE_NOT_ELIGIBLE
            );
        }
    }


    /**
     * Ensures a credential lifecycle operation does
     * not violate persisted timestamp ordering.
     */
    private void validateCredentialTimestamp(
            NodeCredential credential,
            Instant operationTime
    ) {

        if (operationTime.isBefore(
                credential.getCreatedAt()
        )) {

            throw new CredentialConflictException(
                    Reason.INVALID_CREDENTIAL_TIMESTAMP
            );
        }


        Instant lastUsedAt =
                credential.getLastUsedAt();


        if (lastUsedAt != null
                && operationTime.isBefore(lastUsedAt)) {

            throw new CredentialConflictException(
                    Reason.INVALID_CREDENTIAL_TIMESTAMP
            );
        }
    }


    /**
     * Validates and normalizes a credential
     * revocation reason.
     */
    private String normalizeRevocationReason(
            String reason
    ) {

        if (reason == null || reason.isBlank()) {

            throw new CredentialConflictException(
                    Reason.INVALID_REVOCATION_REASON
            );
        }


        String normalizedReason =
                reason.strip();


        if (normalizedReason.length()
                > MAX_REVOCATION_REASON_LENGTH
                || normalizedReason.indexOf('\0') >= 0) {

            throw new CredentialConflictException(
                    Reason.INVALID_REVOCATION_REASON
            );
        }


        return normalizedReason;
    }

}
