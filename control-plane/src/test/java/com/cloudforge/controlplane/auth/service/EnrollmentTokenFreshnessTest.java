
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies enrollment token freshness when an existing
 * persistence context contains outdated entity state.
 */
@SpringBootTest
@ActiveProfiles("test")
class EnrollmentTokenFreshnessTest {

    @Autowired
    private EnrollmentTokenService service;

    @Autowired
    private EnrollmentTokenRepository tokenRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    @PersistenceContext
    private EntityManager entityManager;

    private TransactionTemplate transaction;

    private TransactionTemplate independentTransaction;

    private final List<UUID> tokenIds =
            new ArrayList<>();

    private final List<UUID> nodeIds =
            new ArrayList<>();


    @BeforeEach
    void setUp() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(20);

        independentTransaction =
                new TransactionTemplate(
                        transactionManager
                );

        independentTransaction.setPropagationBehavior(
                TransactionDefinition
                        .PROPAGATION_REQUIRES_NEW
        );

        independentTransaction.setTimeout(20);
    }


    @AfterEach
    void cleanUp() {

        if (transaction == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {

            for (UUID tokenId : tokenIds) {

                jdbcTemplate.update(
                        "DELETE FROM enrollment_tokens WHERE id = ?",
                        tokenId
                );
            }

            for (UUID nodeId : nodeIds) {

                jdbcTemplate.update(
                        "DELETE FROM nodes WHERE id = ?",
                        nodeId
                );
            }
        });
    }


    private IssuedEnrollmentToken issueTrackedToken() {

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "Freshness test token",
                        null
                );

        tokenIds.add(issued.tokenId());

        return issued;
    }


    private Node persistTrackedNode() {

        String suffix =
                UUID.randomUUID().toString();

        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "freshness-node-" + suffix,
                "freshness-host-" + suffix,
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                now
        );

        Node saved =
                nodeRepository.saveAndFlush(node);

        nodeIds.add(saved.getId());

        return saved;
    }


    @Test
    void shouldRejectRevokedTokenAlreadyLoadedInContext() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> transaction.executeWithoutResult(
                                status -> {

                                    EnrollmentToken cached =
                                            tokenRepository
                                                    .findById(
                                                        issued.tokenId()
                                                    )
                                                    .orElseThrow();

                                    assertFalse(
                                            cached.isRevoked()
                                    );

                                    // Suspend the first transaction.
                                    // Revoke and commit independently.

                                    independentTransaction
                                            .executeWithoutResult(
                                                inner -> service.revokeToken(
                                                    issued.tokenId()
                                                )
                                            );

                                    // The original persistence context
                                    // still contains the cached object.

                                    assertTrue(
                                            entityManager.contains(cached)
                                    );

                                    assertFalse(
                                            cached.isRevoked(),
                                            "Expected stale cached entity"
                                    );

                                    // The production service must
                                    // refresh and reject the token.

                                    service.lockUsableToken(
                                            issued.rawToken()
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.TOKEN_REVOKED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectConsumedTokenAlreadyLoadedInContext() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> transaction.executeWithoutResult(
                                status -> {

                                    EnrollmentToken cached =
                                            tokenRepository
                                                    .findById(
                                                        issued.tokenId()
                                                    )
                                                    .orElseThrow();

                                    assertFalse(
                                            cached.isConsumed()
                                    );

                                    // Another transaction consumes
                                    // the token and commits.

                                    independentTransaction
                                            .executeWithoutResult(inner -> {

                                                EnrollmentToken locked =
                                                        service.lockUsableToken(
                                                            issued.rawToken()
                                                        );

                                                Node node =
                                                        persistTrackedNode();

                                                service.consumeLockedToken(
                                                        locked,
                                                        node
                                                );
                                            });

                                    assertFalse(
                                            cached.isConsumed(),
                                            "Expected stale cached entity"
                                    );

                                    service.lockUsableToken(
                                            issued.rawToken()
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.TOKEN_CONSUMED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectRevocationWhenCachedTokenWasConsumed() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> transaction.executeWithoutResult(
                                status -> {

                                    EnrollmentToken cached =
                                            tokenRepository
                                                    .findById(
                                                        issued.tokenId()
                                                    )
                                                    .orElseThrow();

                                    assertFalse(
                                            cached.isConsumed()
                                    );

                                    independentTransaction
                                            .executeWithoutResult(inner -> {

                                                EnrollmentToken locked =
                                                        service.lockUsableToken(
                                                            issued.rawToken()
                                                        );

                                                Node node =
                                                        persistTrackedNode();

                                                service.consumeLockedToken(
                                                        locked,
                                                        node
                                                );
                                            });

                                    assertFalse(
                                            cached.isConsumed(),
                                            "Expected stale cached entity"
                                    );

                                    service.revokeToken(
                                            issued.tokenId()
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.REVOCATION_NOT_ALLOWED,
                exception.getReason()
        );

        EnrollmentToken persisted =
                tokenRepository
                        .findById(issued.tokenId())
                        .orElseThrow();

        assertTrue(persisted.isConsumed());

        assertFalse(persisted.isRevoked());
    }
}
