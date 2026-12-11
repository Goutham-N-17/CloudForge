package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandClaimWiringTest {

    // ========================================================
    // A. Spring-managed dependencies
    // ========================================================

    @Autowired
    private CommandClaimService claimService;

    @Autowired
    private CommandClaimTransaction claimTransaction;

    @Autowired
    private CommandClaimAuthenticator authenticator;

    @Autowired
    private CommandClaimEligibilityPolicy eligibilityPolicy;

    @Autowired
    private CommandLeaseTokenService leaseTokenService;

    @Autowired
    private CommandRepository commandRepository;

    @Autowired
    private CommandAttemptRepository attemptRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final CommandClaimRequest REQUEST =
            new CommandClaimRequest(1L);

    private static final String CREDENTIAL =
            "synthetic-test-credential";

    // ========================================================
    // B. Database safety
    // ========================================================

    @BeforeEach
    void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    // ========================================================
    // C. Dependency integration
    // ========================================================

    @Test
    void shouldInjectAllCommandClaimComponents() {

        assertAll(

                () -> assertNotNull(claimService),

                () -> assertNotNull(claimTransaction),

                () -> assertNotNull(authenticator),

                () -> assertNotNull(eligibilityPolicy),

                () -> assertNotNull(leaseTokenService),

                () -> assertNotNull(commandRepository),

                () -> assertNotNull(attemptRepository),

                () -> assertNotNull(nodeRepository),

                () -> assertNotNull(entityManager),

                () -> assertNotNull(clock),

                () -> assertNotNull(transactionManager)
        );
    }

    @Test
    void shouldUseExistingUtcClock() {

        assertEquals(
                ZoneOffset.UTC,
                clock.getZone()
        );
    }

    // ========================================================
    // D. Transactional proxy verification
    // ========================================================

    @Test
    void shouldProxyPublicClaimService() {

        assertTrue(
                AopUtils.isAopProxy(claimService)
        );
    }

    @Test
    void shouldProxyInternalClaimTransaction() {

        assertTrue(
                AopUtils.isAopProxy(claimTransaction)
        );
    }

    @Test
    void shouldProxyClaimAuthenticator() {

        assertTrue(
                AopUtils.isAopProxy(authenticator)
        );
    }

    @Test
    void shouldUseSeparateTransactionalComponents() {

        assertNotSame(
                claimService,
                claimTransaction
        );

        assertNotSame(
                claimTransaction,
                authenticator
        );

        assertEquals(
                CommandClaimService.class,
                AopUtils.getTargetClass(claimService)
        );

        assertEquals(
                CommandClaimTransaction.class,
                AopUtils.getTargetClass(claimTransaction)
        );

        assertEquals(
                CommandClaimAuthenticator.class,
                AopUtils.getTargetClass(authenticator)
        );
    }

    // ========================================================
    // E. Public transaction boundary
    // ========================================================

    @Test
    void shouldRejectClaimInsideExistingTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.executeWithoutResult(status -> {

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> claimService.claim(
                            UUID.randomUUID(),
                            CREDENTIAL,
                            REQUEST
                    )
            );

            status.setRollbackOnly();
        });

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    // ========================================================
    // F. Mandatory authentication transaction
    // ========================================================

    @Test
    void shouldRejectAuthenticationOutsideTransaction() {

        assertThrows(
                IllegalTransactionStateException.class,
                () -> authenticator.authenticateForClaim(
                        UUID.randomUUID(),
                        CREDENTIAL,
                        REQUEST
                )
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    @Test
    void shouldAllowAuthenticatorToJoinExistingTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.executeWithoutResult(status -> {

            AuthenticationException exception =
                    assertThrows(
                            AuthenticationException.class,
                            () -> authenticator.authenticateForClaim(
                                    UUID.randomUUID(),
                                    null,
                                    REQUEST
                            )
                    );

            assertEquals(
                    AuthenticationException.Reason
                            .MISSING_CREDENTIAL,
                    exception.getReason()
            );

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            status.setRollbackOnly();
        });

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    // ========================================================
    // G. Independent transaction execution
    // ========================================================

    @Test
    void shouldStartIndependentTransactionForClaiming() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> claimTransaction.claim(
                                UUID.randomUUID(),
                                null,
                                REQUEST
                        )
                );

        // Reaching credential validation proves that
        // mandatory transaction propagation succeeded.

        assertEquals(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL,
                exception.getReason()
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    // ========================================================
    // H. Authentication failure propagation
    // ========================================================

    @Test
    void shouldRejectUnknownNodeThroughPublicService() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> claimService.claim(
                                UUID.randomUUID(),
                                CREDENTIAL,
                                REQUEST
                        )
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    @Test
    void shouldRejectMissingCredentialThroughPublicService() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> claimService.claim(
                                UUID.randomUUID(),
                                null,
                                REQUEST
                        )
                );

        assertEquals(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL,
                exception.getReason()
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    @Test
    void shouldRemainUsableAfterFailedClaimTransactions() {

        for (int index = 0; index < 3; index++) {

            AuthenticationException exception =
                    assertThrows(
                            AuthenticationException.class,
                            () -> claimService.claim(
                                    UUID.randomUUID(),
                                    CREDENTIAL,
                                    REQUEST
                            )
                    );

            assertEquals(
                    AuthenticationException.Reason
                            .INVALID_CREDENTIAL,
                    exception.getReason()
            );

            assertFalse(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );
        }

        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );
    }
}