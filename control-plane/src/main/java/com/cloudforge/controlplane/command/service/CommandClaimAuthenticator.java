package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;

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
 * Establishes transaction-bound authentication
 * for command claiming.
 *
 * The target node's write lock is acquired before
 * credential authentication, preserving the
 * established node-first locking protocol.
 *
 * The caller must own the surrounding transaction
 * and retain it until command allocation completes.
 */
@Service
public class CommandClaimAuthenticator {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final NodeRepository nodeRepository;

    private final NodeAuthenticationService authenticationService;

    private final CommandClaimEligibilityPolicy eligibilityPolicy;

    private final EntityManager entityManager;

    // ========================================================
    // B. Constructor injection
    // ========================================================

    public CommandClaimAuthenticator(
            NodeRepository nodeRepository,
            NodeAuthenticationService authenticationService,
            CommandClaimEligibilityPolicy eligibilityPolicy,
            EntityManager entityManager
    ) {

        this.nodeRepository =
                Objects.requireNonNull(nodeRepository);

        this.authenticationService =
                Objects.requireNonNull(authenticationService);

        this.eligibilityPolicy =
                Objects.requireNonNull(eligibilityPolicy);

        this.entityManager =
                Objects.requireNonNull(entityManager);
    }

    // ========================================================
    // C. Transaction-bound authentication
    // ========================================================

    /**
     * Locks the requested node, authenticates its
     * current credential and verifies its registration
     * epoch.
     *
     * The returned node remains managed and locked
     * within the surrounding transaction.
     *
     * No command or execution attempt is allocated
     * by this component.
     */
    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public Node authenticateForClaim(
            UUID nodeId,
            String rawCredential,
            CommandClaimRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Target node ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command claim request is required"
        );

        // Reject missing credentials before acquiring
        // a database lock.

        if (rawCredential == null
                || rawCredential.isBlank()) {

            throw new AuthenticationException(
                    AuthenticationException.Reason
                            .MISSING_CREDENTIAL
            );
        }

        // Acquire and refresh the authoritative node
        // before credential authentication.

        Node node = lockNode(nodeId);

        // Authentication joins the caller's transaction.

        AuthenticatedNode authenticatedNode =
                authenticationService.authenticate(
                        nodeId,
                        rawCredential
                );

        // Validate ownership and registration epoch
        // using the currently locked node.

        eligibilityPolicy.validateIdentity(
                node,
                authenticatedNode,
                request
        );

        return node;
    }

    // ========================================================
    // D. Pessimistic node locking
    // ========================================================

    private Node lockNode(UUID nodeId) {

        Node node =
                nodeRepository.findById(nodeId)
                        .orElseThrow(
                                this::authenticationFailed
                        );

        try {

            entityManager.refresh(
                    node,
                    LockModeType.PESSIMISTIC_WRITE
            );

        } catch (EntityNotFoundException exception) {

            throw authenticationFailed();
        }

        return node;
    }

    // ========================================================
    // E. Sanitized authentication failure
    // ========================================================

    private AuthenticationException authenticationFailed() {

        return new AuthenticationException(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL
        );
    }
}