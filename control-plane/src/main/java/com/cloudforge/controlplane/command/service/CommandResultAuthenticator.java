package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;
import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

/**
 * Authenticates command result submissions while holding
 * a pessimistic write lock on the submitting node.
 *
 * <p>This component must execute inside the enclosing
 * command result transaction. The acquired node lock
 * remains held until that transaction completes.</p>
 *
 * <p>Result reporting does not require a fresh heartbeat
 * or a READY node. Existing credential authentication
 * and node lifecycle restrictions remain applicable.</p>
 *
 * <p>Execution attempt ownership and lease authorization
 * are validated separately.</p>
 */
@Service
public class CommandResultAuthenticator {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final NodeRepository nodeRepository;

    private final NodeAuthenticationService
            nodeAuthenticationService;

    private final EntityManager entityManager;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandResultAuthenticator(
            NodeRepository nodeRepository,
            NodeAuthenticationService nodeAuthenticationService,
            EntityManager entityManager
    ) {

        this.nodeRepository =
                Objects.requireNonNull(
                        nodeRepository,
                        "Node repository is required"
                );

        this.nodeAuthenticationService =
                Objects.requireNonNull(
                        nodeAuthenticationService,
                        "Node authentication service is required"
                );

        this.entityManager =
                Objects.requireNonNull(
                        entityManager,
                        "Entity manager is required"
                );
    }

    // ========================================================
    // C. Transactional result authentication
    // ========================================================

    /**
     * Authenticates the submitting node and returns its
     * current locked, managed entity.
     *
     * @param nodeId requested node identifier
     * @param rawCredential presented node credential
     * @param request command result submission
     * @return authenticated and locked node
     */
    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public Node authenticateForResult(
            UUID nodeId,
            String rawCredential,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        validateCredentialPresence(rawCredential);

        Node node = lockNode(nodeId);

        AuthenticatedNode authenticatedNode =
                nodeAuthenticationService.authenticate(
                        nodeId,
                        rawCredential
                );

        validateAuthenticatedIdentity(
                nodeId,
                node,
                authenticatedNode
        );

        validateRegistrationEpoch(
                node,
                authenticatedNode,
                request
        );

        return node;
    }

    // ========================================================
    // D. Credential presence validation
    // ========================================================

    private static void validateCredentialPresence(
            String rawCredential
    ) {

        if (rawCredential == null
                || rawCredential.isBlank()) {

            throw invalidCredential();
        }
    }

    // ========================================================
    // E. Pessimistic node locking
    // ========================================================

    private Node lockNode(UUID nodeId) {

        Node node =
                nodeRepository.findById(nodeId)
                        .orElseThrow(
                                CommandResultAuthenticator
                                        ::invalidCredential
                        );

        try {

            entityManager.refresh(
                    node,
                    LockModeType.PESSIMISTIC_WRITE
            );

        } catch (EntityNotFoundException exception) {

            throw invalidCredential();
        }

        return node;
    }

    // ========================================================
    // F. Authenticated identity validation
    // ========================================================

    private static void validateAuthenticatedIdentity(
            UUID requestedNodeId,
            Node lockedNode,
            AuthenticatedNode authenticatedNode
    ) {

        Objects.requireNonNull(
                authenticatedNode,
                "Authenticated node is required"
        );

        if (!requestedNodeId.equals(
                lockedNode.getId()
        ) || !requestedNodeId.equals(
                authenticatedNode.nodeId()
        )) {

            throw invalidCredential();
        }
    }

    // ========================================================
    // G. Registration epoch validation
    // ========================================================

    private static void validateRegistrationEpoch(
            Node lockedNode,
            AuthenticatedNode authenticatedNode,
            CommandResultRequest request
    ) {

        long currentEpoch =
                lockedNode.getRegistrationEpoch();

        if (authenticatedNode.registrationEpoch()
                != currentEpoch

                || request.registrationEpoch()
                != currentEpoch) {

            throw new CommandResultRejectedException(
                    CommandResultRejectionReason
                            .REGISTRATION_EPOCH_MISMATCH
            );
        }
    }

    // ========================================================
    // H. Sanitized authentication failure
    // ========================================================

    private static AuthenticationException
            invalidCredential() {

        return new AuthenticationException(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL
        );
    }
}