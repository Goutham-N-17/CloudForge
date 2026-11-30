
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.config.SecurityProperties;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Authenticates Node Agents using opaque credentials.
 *
 * Raw credentials are never persisted or logged.
 *
 * Every authentication attempt validates the credential
 * against the database.
 */
@Service
public class NodeAuthenticationService {

    private final NodeCredentialRepository credentialRepository;

    private final SecretHasher secretHasher;

    private final SecurityProperties securityProperties;

    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;


    public NodeAuthenticationService(
        NodeCredentialRepository credentialRepository,
        SecretHasher secretHasher,
        SecurityProperties securityProperties,
        Clock clock
    ) {

        this.credentialRepository = credentialRepository;

        this.secretHasher = secretHasher;

        this.securityProperties = securityProperties;

        this.clock = clock;

    }


    // ==========================================
    // Credential usage tracking
    // ==========================================

    /**
     * Updates the credential usage timestamp only
     * when the configured interval has elapsed.
     *
     * The conditional database update protects
     * against concurrent usage updates and
     * credential revocation.
     */
    private void updateCredentialUsageIfDue(
            NodeCredential credential
    ) {

        Duration minimumInterval =
                securityProperties
                        .credential()
                        .usageUpdateInterval();


        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);


        // Avoid unnecessary database UPDATE statements
        // when the credential usage interval has
        // not yet elapsed.

        if (!credential.shouldUpdateLastUsed(
                now,
                minimumInterval
        )) {

            return;
        }


        Instant cutoff =
                now.minus(minimumInterval);


        // PostgreSQL rechecks the update conditions
        // against the current database row.

        credentialRepository.updateLastUsedIfDue(
            credential.getId(),
            now,
            cutoff
        );


        // Refresh after the bulk update because JPQL
        // modifying queries bypass the persistence
        // context's managed entity state.

        entityManager.refresh(credential);


        // A concurrent revocation may have prevented
        // the usage update from succeeding.

        if (!credential.isActive()) {

            throw new AuthenticationException(
                    AuthenticationException.Reason
                            .INVALID_CREDENTIAL
            );
        }
    }


    // ==========================================
    // Node authentication
    // ==========================================

    /**
     * Authenticates a credential presented for a
     * particular Node Agent identity.
     *
     * The returned identity represents the state
     * observed during authentication.
     */
    @Transactional
    public AuthenticatedNode authenticate(
            UUID requestedNodeId,
            String rawCredential
    ) {

        Objects.requireNonNull(
                requestedNodeId,
                "Requested node ID is required"
        );


        // Validate before performing database queries.

        validateCredentialFormat(rawCredential);


        // Calculate the hash of the presented credential.

        String credentialHash =
                secretHasher.hash(rawCredential);


        // Only active credentials are eligible.

        NodeCredential credential =
                credentialRepository
                        .findActiveByCredentialHash(
                                credentialHash
                        )
                        .orElseThrow(

                                () -> new AuthenticationException(
                                        AuthenticationException.Reason
                                                .INVALID_CREDENTIAL
                                )
                        );


        // Obtain current credential state instead of
        // relying on an existing managed entity.

        entityManager.refresh(credential);

        if (!credential.isActive()) {

            throw new AuthenticationException(
                    AuthenticationException.Reason
                            .INVALID_CREDENTIAL
            );
        }


        // A credential may authenticate only its
        // associated node.

        validateNodeOwnership(
                credential,
                requestedNodeId
        );


        // Obtain current node lifecycle state.

        Node node = credential.getNode();

        entityManager.refresh(node);

        validateNodeStatus(node.getStatus());

        updateCredentialUsageIfDue(credential);


        // Return verified identity without exposing
        // raw credentials, hashes or JPA entities.

        return new AuthenticatedNode(
                node.getId(),
                credential.getId(),
                node.getStatus(),
                node.getRegistrationEpoch()
        );
    }


    // ==========================================
    // Credential format validation
    // ==========================================

    private void validateCredentialFormat(
            String rawCredential
    ) {

        if (rawCredential == null
                || rawCredential.isBlank()) {

            throw new AuthenticationException(
                    AuthenticationException.Reason
                            .MISSING_CREDENTIAL
            );
        }


        if (!secretHasher.isValidSecretFormat(
                rawCredential
        )) {

            throw new AuthenticationException(
                    AuthenticationException.Reason
                            .MALFORMED_CREDENTIAL
            );
        }
    }


    // ==========================================
    // Node ownership validation
    // ==========================================

    private void validateNodeOwnership(
            NodeCredential credential,
            UUID requestedNodeId
    ) {

        if (!credential.belongsToNode(
                requestedNodeId
        )) {

            throw new NodeAccessDeniedException(
                    NodeAccessDeniedException.Reason
                            .NODE_MISMATCH
            );
        }
    }


    // ==========================================
    // Node lifecycle validation
    // ==========================================

    private void validateNodeStatus(
            NodeStatus status
    ) {

        switch (status) {

            case REGISTERING,
                 READY,
                 SUSPECT,
                 UNREACHABLE,
                 DRAINING -> {

                // Authentication permitted.
            }

            case DISABLED -> {

                throw new NodeAccessDeniedException(
                        NodeAccessDeniedException.Reason
                                .NODE_DISABLED
                );
            }

            case REMOVED -> {

                throw new NodeAccessDeniedException(
                        NodeAccessDeniedException.Reason
                                .NODE_REMOVED
                );
            }
        }
    }
}
