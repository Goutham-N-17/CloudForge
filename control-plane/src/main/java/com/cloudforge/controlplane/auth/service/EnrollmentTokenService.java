
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.config.SecurityProperties;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Manages CloudForge enrollment token operations.
 *
 * Enrollment tokens are high-entropy, short-lived,
 * single-use opaque secrets.
 *
 * Only token hashes are persisted in PostgreSQL.
 *
 * Administrative authorization must be enforced
 * before exposing issuance operations externally.
 */
@Service
public class EnrollmentTokenService {

    private static final int MAX_DESCRIPTION_LENGTH = 255;

    private final EnrollmentTokenRepository tokenRepository;

    private final SecretGenerator secretGenerator;

    private final SecretHasher secretHasher;

    private final SecurityProperties securityProperties;

    private final Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * Constructor dependency injection.
     */
    public EnrollmentTokenService(
            EnrollmentTokenRepository tokenRepository,
            SecretGenerator secretGenerator,
            SecretHasher secretHasher,
            SecurityProperties securityProperties,
            Clock clock
    ) {

        this.tokenRepository = tokenRepository;

        this.secretGenerator = secretGenerator;

        this.secretHasher = secretHasher;

        this.securityProperties = securityProperties;

        this.clock = clock;
    }


    /**
     * Issues and persists a new enrollment token.
     *
     * The raw token is returned through the issuance DTO
     * and must never be persisted or logged.
     *
     * A null lifetime selects the configured default.
     *
     * @param description optional token description
     * @param lifetime requested token lifetime
     * @return newly issued enrollment token
     */
    @Transactional
    public IssuedEnrollmentToken issueToken(
            String description,
            Duration lifetime
    ) {

        // 1. Resolve and validate the requested policy.

        Duration effectiveLifetime =
                resolveLifetime(lifetime);

        String normalizedDescription =
                normalizeDescription(description);


        // 2. Generate a new cryptographically secure token.

        String rawToken =
                secretGenerator.generateSecret();


        // 3. Hash the canonical encoded token.

        String tokenHash =
                secretHasher.hash(rawToken);


        // 4. Calculate creation and expiration timestamps.

        Instant createdAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        Instant expiresAt =
                createdAt.plus(effectiveLifetime)
                        .truncatedTo(ChronoUnit.MICROS);


        // 5. Construct the persistent entity.

        EnrollmentToken token =
                new EnrollmentToken(
                        tokenHash,
                        normalizedDescription,
                        createdAt,
                        expiresAt
                );


        // 6. Persist the entity and flush pending changes.

        EnrollmentToken savedToken =
                tokenRepository.saveAndFlush(token);


        // 7. Return the issuance response.

        return new IssuedEnrollmentToken(

                savedToken.getId(),

                rawToken,

                savedToken.getCreatedAt(),

                savedToken.getExpiresAt()
        );
    }

    /**
     * Acquires a pessimistic write lock on an enrollment
     * token and validates its current lifecycle state.
     *
     * This method must participate in an existing
     * registration transaction.
     *
     * The caller must retain that transaction until
     * token consumption and credential issuance finish.
     *
     * @param rawToken submitted enrollment token
     * @return locked and currently usable token entity
     */

    /**
     * Acquires a pessimistic write lock and validates
     * the latest enrollment token lifecycle state.
     *
     * The surrounding registration transaction retains
     * the row lock until commit or rollback.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public EnrollmentToken lockUsableToken(
            String rawToken
    ) {

        // Reject malformed tokens before database access.

        if (!secretHasher.isValidSecretFormat(rawToken)) {

            throw new EnrollmentTokenException(
                    Reason.INVALID_TOKEN
            );
        }

        String tokenHash =
                secretHasher.hash(rawToken);


        // Acquire the database row lock.

        EnrollmentToken token =
                tokenRepository
                        .findByHashForUpdate(tokenHash)
                        .orElseThrow(
                                () -> new EnrollmentTokenException(
                                        Reason.INVALID_TOKEN
                                )
                        );


        // Reload the current database state to avoid
        // validating an outdated managed entity.

        entityManager.refresh(
                token,
                LockModeType.PESSIMISTIC_WRITE
        );


        // Read the time after locking and refreshing.

        Instant now = clock.instant();

        validateUsableToken(token, now);

        return token;
    }



    /**
     * Consumes a locked enrollment token as part of
     * the surrounding node registration transaction.
     *
     * The token must have been obtained through
     * lockUsableToken() in the current transaction.
     *
     * The node must already be persisted and managed
     * by the current persistence context.
     *
     * @param token locked enrollment token
     * @param node registered node
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void consumeLockedToken(
            EnrollmentToken token,
            Node node
    ) {

        // 1. Validate required arguments.

        Objects.requireNonNull(
                token,
                "Enrollment token is required"
        );

        Objects.requireNonNull(
                node,
                "Node is required"
        );


        // 2. Require a managed, persisted token.

        if (token.getId() == null
                || !entityManager.contains(token)) {

            throw new IllegalStateException(
                    "Enrollment token must be managed"
            );
        }


        // 3. Verify that the token holds a write lock.

        if (entityManager.getLockMode(token)
                != LockModeType.PESSIMISTIC_WRITE) {

            throw new IllegalStateException(
                    "Enrollment token must hold a write lock"
            );
        }


        // 4. Require a managed, persisted node.

        if (node.getId() == null
                || !entityManager.contains(node)) {

            throw new IllegalStateException(
                    "Node must be managed"
            );
        }


        // 5. Revalidate the token using the current time.

        Instant now = clock.instant();

        validateUsableToken(token, now);


        // 6. Normalize the persisted consumption timestamp.

        Instant consumedAt =
                now.truncatedTo(ChronoUnit.MICROS);

        validateUsableToken(token, consumedAt);


        // 7. Apply the existing entity lifecycle operation.

        token.consume(node, consumedAt);


        // 8. Flush changes without committing the transaction.

        tokenRepository.flush();
    }


    /**
     * Revokes an existing unused enrollment token.
     *
     * Revocation is idempotent. Repeated revocation
     * requests do not modify the original timestamp.
     *
     * Consumed enrollment tokens cannot be revoked.
     * Expired but unused tokens may be revoked.
     *
     * Administrative authorization must be enforced
     * before exposing this operation externally.
     *
     * @param tokenId enrollment token identifier
     */

    /**
     * Revokes an existing unused enrollment token.
     *
     * Revocation remains idempotent and preserves
     * the original revocation timestamp.
     */
    @Transactional
    public void revokeToken(UUID tokenId) {

        Objects.requireNonNull(
                tokenId,
                "Token ID is required"
        );


        // Acquire the database row lock.

        EnrollmentToken token =
                tokenRepository
                        .findByIdForUpdate(tokenId)
                        .orElseThrow(
                                () -> new EnrollmentTokenException(
                                        Reason.TOKEN_NOT_FOUND
                                )
                        );


        // Reload the latest database lifecycle state.

        entityManager.refresh(
                token,
                LockModeType.PESSIMISTIC_WRITE
        );


        if (token.isConsumed()) {

            throw new EnrollmentTokenException(
                    Reason.REVOCATION_NOT_ALLOWED
            );
        }


        if (token.isRevoked()) {

            return;
        }


        Instant revokedAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);


        if (revokedAt.isBefore(token.getCreatedAt())) {

            throw new EnrollmentTokenException(
                    Reason.REVOCATION_NOT_ALLOWED
            );
        }


        token.revoke(revokedAt);

        tokenRepository.flush();
    }





    /**
     * Resolves the requested duration against
     * the configured enrollment lifetime policy.
     */
    private Duration resolveLifetime(
            Duration requestedLifetime
    ) {

        SecurityProperties.Enrollment policy =
                securityProperties.enrollment();

        Duration effectiveLifetime =
                requestedLifetime == null

                        ? policy.defaultLifetime()

                        : requestedLifetime;

        if (effectiveLifetime.compareTo(
                policy.minimumLifetime()
        ) < 0

                || effectiveLifetime.compareTo(
                policy.maximumLifetime()
        ) > 0) {

            throw new EnrollmentTokenException(
                    Reason.INVALID_LIFETIME
            );
        }

        return effectiveLifetime;
    }


    /**
     * Normalizes optional token descriptions.
     *
     * Null or blank descriptions become null.
     * Nonblank descriptions must not exceed
     * the database column capacity.
     */
    private String normalizeDescription(
            String description
    ) {

        if (description == null
                || description.isBlank()) {

            return null;
        }

        String normalized =
                description.strip();

        if (normalized.length()
                > MAX_DESCRIPTION_LENGTH) {

            throw new EnrollmentTokenException(
                    Reason.INVALID_DESCRIPTION
            );
        }

        return normalized;
    }


    /**
     * Validates the enrollment token lifecycle.
     *
     * Registration operations must perform this
     * validation while holding the token row lock.
     */
    private void validateUsableToken(
            EnrollmentToken token,
            Instant now
    ) {

        if (token.isConsumed()) {
            throw new EnrollmentTokenException(
                    Reason.TOKEN_CONSUMED
            );
        }

        if (token.isRevoked()) {
            throw new EnrollmentTokenException(
                    Reason.TOKEN_REVOKED
            );
        }

        if (token.isExpired(now)) {
            throw new EnrollmentTokenException(
                    Reason.TOKEN_EXPIRED
            );
        }

        if (now.isBefore(token.getCreatedAt())) {
            throw new EnrollmentTokenException(
                    Reason.INVALID_TOKEN
            );
        }
    }

}
