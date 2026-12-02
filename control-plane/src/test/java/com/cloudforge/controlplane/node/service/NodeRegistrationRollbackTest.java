
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;

import org.aopalliance.intercept.MethodInterceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(NodeRegistrationRollbackTest.FailureConfiguration.class)
class NodeRegistrationRollbackTest {

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FailureController failureController;


    // ==========================================
    // Failure injection infrastructure
    // ==========================================

    enum FailurePoint {

        BEFORE_TOKEN_CONSUMPTION,

        AFTER_TOKEN_CONSUMPTION,

        BEFORE_CREDENTIAL_ISSUANCE,

        AFTER_CREDENTIAL_ISSUANCE,

        INVALID_CREDENTIAL_RESPONSE
    }


    record FailurePlan(
            FailurePoint point,
            Runnable verification
    ) {
    }


    static final class SimulatedRegistrationFailure
            extends RuntimeException {

        SimulatedRegistrationFailure(FailurePoint point) {

            super("Simulated registration failure: " + point);
        }
    }


    static final class FailureController {

        private final AtomicReference<FailurePlan> activePlan =
                new AtomicReference<>();


        void arm(
                FailurePoint point,
                Runnable verification
        ) {

            if (!activePlan.compareAndSet(
                    null,
                    new FailurePlan(point, verification)
            )) {

                throw new IllegalStateException(
                        "A failure plan is already active"
                );
            }
        }


        boolean isArmed() {

            return activePlan.get() != null;
        }


        void clear() {

            activePlan.set(null);
        }


        boolean trigger(FailurePoint point) {

            FailurePlan plan = activePlan.get();

            if (plan == null || plan.point() != point) {

                return false;
            }

            if (!activePlan.compareAndSet(plan, null)) {

                return false;
            }

            plan.verification().run();

            return true;
        }


        void failIfArmed(FailurePoint point) {

            if (trigger(point)) {

                throw new SimulatedRegistrationFailure(
                        point
                );
            }
        }
    }


    @TestConfiguration(proxyBeanMethods = false)
    static class FailureConfiguration {

        @Bean
        @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        static FailureController failureController() {

            return new FailureController();
        }


        @Bean
        static BeanPostProcessor registrationFailureInterceptor(
                FailureController controller
        ) {

            return new BeanPostProcessor() {

                @Override
                public Object postProcessAfterInitialization(
                        Object bean,
                        String beanName
                ) {

                    Class<?> targetClass =
                            AopUtils.getTargetClass(bean);

                    boolean enrollmentService =
                            EnrollmentTokenService.class
                                    .isAssignableFrom(targetClass);

                    boolean credentialService =
                            NodeCredentialService.class
                                    .isAssignableFrom(targetClass);

                    if (!enrollmentService
                            && !credentialService) {

                        return bean;
                    }

                    ProxyFactory factory =
                            new ProxyFactory(bean);

                    factory.setProxyTargetClass(true);

                    factory.addAdvice(
                            (MethodInterceptor) invocation -> {

                                String method =
                                        invocation.getMethod()
                                                .getName();

                                if (enrollmentService
                                        && method.equals(
                                                "consumeLockedToken"
                                        )) {

                                    controller.failIfArmed(
                                            FailurePoint
                                                    .BEFORE_TOKEN_CONSUMPTION
                                    );

                                    Object result =
                                            invocation.proceed();

                                    controller.failIfArmed(
                                            FailurePoint
                                                    .AFTER_TOKEN_CONSUMPTION
                                    );

                                    return result;
                                }

                                if (credentialService
                                        && method.equals(
                                                "issueInitialCredential"
                                        )) {

                                    controller.failIfArmed(
                                            FailurePoint
                                                    .BEFORE_CREDENTIAL_ISSUANCE
                                    );

                                    Object result =
                                            invocation.proceed();

                                    controller.failIfArmed(
                                            FailurePoint
                                                    .AFTER_CREDENTIAL_ISSUANCE
                                    );

                                    if (controller.trigger(
                                            FailurePoint
                                                    .INVALID_CREDENTIAL_RESPONSE
                                    )) {

                                        return null;
                                    }

                                    return result;
                                }

                                return invocation.proceed();
                            }
                    );

                    return factory.getProxy();
                }
            };
        }
    }


    // ==========================================
    // Database safety and cleanup
    // ==========================================

    @BeforeEach
    void prepareDatabase() {

        failureController.clear();

        verifyTestDatabase();

        cleanDatabase();

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }


    @AfterEach
    void cleanupDatabase() {

        failureController.clear();

        verifyTestDatabase();

        cleanDatabase();
    }


    private void verifyTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        if (!"cloudforge_test".equals(database)) {

            throw new IllegalStateException(
                    "Rollback tests require cloudforge_test"
            );
        }
    }


    private void cleanDatabase() {

        jdbcTemplate.update(
                "DELETE FROM node_metrics"
        );

        jdbcTemplate.update(
                "DELETE FROM node_credentials"
        );

        jdbcTemplate.update(
                "DELETE FROM enrollment_tokens"
        );

        jdbcTemplate.update(
                "DELETE FROM nodes"
        );
    }


    // ==========================================
    // Test helpers
    // ==========================================

    private IssuedEnrollmentToken issueToken() {

        return enrollmentTokenService.issueToken(
                "Registration rollback test",
                Duration.ofMinutes(15)
        );
    }


    private NodeRegistrationRequest request(
            String token,
            String nodeName
    ) {

        return new NodeRegistrationRequest(
                token,
                nodeName,
                "worker-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                4096L,
                51200L
        );
    }


    private long nodeCount() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM nodes",
                Long.class
        );
    }


    private long credentialCount() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM node_credentials",
                Long.class
        );
    }


    private long consumedTokenCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM enrollment_tokens
                WHERE consumed_at IS NOT NULL
                """,
                Long.class
        );
    }


    private void assertTransactionActive() {

        assertTrue(
                TransactionSynchronizationManager
                        .isActualTransactionActive(),
                "Registration transaction must be active"
        );
    }


    private void assertDatabaseState(
            long nodes,
            long consumedTokens,
            long credentials
    ) {

        assertEquals(nodes, nodeCount());

        assertEquals(
                consumedTokens,
                consumedTokenCount()
        );

        assertEquals(
                credentials,
                credentialCount()
        );
    }


    private void assertTokenRemainsUsable(UUID tokenId) {

        var row = jdbcTemplate.queryForMap(
                """
                SELECT consumed_at,
                       consumed_by_node_id,
                       revoked_at,
                       expires_at > CURRENT_TIMESTAMP AS unexpired
                FROM enrollment_tokens
                WHERE id = ?
                """,
                tokenId
        );

        assertNull(row.get("consumed_at"));

        assertNull(row.get("consumed_by_node_id"));

        assertNull(row.get("revoked_at"));

        assertEquals(
                Boolean.TRUE,
                row.get("unexpired")
        );
    }


    private void assertCompleteRollback(UUID tokenId) {

        assertFalse(
                failureController.isArmed(),
                "The configured failure must have been triggered"
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertDatabaseState(0, 0, 0);

        assertTokenRemainsUsable(tokenId);
    }


    private void armFailure(
            FailurePoint point,
            long nodes,
            long consumedTokens,
            long credentials
    ) {

        failureController.arm(point, () -> {

            assertTransactionActive();

            assertDatabaseState(
                    nodes,
                    consumedTokens,
                    credentials
            );
        });
    }


    private void verifySimulatedFailure(
            NodeRegistrationRequest request,
            FailurePoint point
    ) {

        var exception = assertThrows(
                SimulatedRegistrationFailure.class,
                () -> registrationService.register(request)
        );

        assertEquals(
                "Simulated registration failure: " + point,
                exception.getMessage()
        );

        assertFalse(failureController.isArmed());
    }


    // ==========================================
    // Test 1
    // ==========================================

    @Test
    void shouldRollbackNodeWhenTokenConsumptionFails() {

        var token = issueToken();

        var point =
                FailurePoint.BEFORE_TOKEN_CONSUMPTION;

        armFailure(point, 1, 0, 0);

        verifySimulatedFailure(
                request(token.rawToken(), "worker-01"),
                point
        );

        assertCompleteRollback(token.tokenId());
    }


    // ==========================================
    // Test 2
    // ==========================================

    @Test
    void shouldRollbackCompletedTokenConsumption() {

        var token = issueToken();

        var point =
                FailurePoint.AFTER_TOKEN_CONSUMPTION;

        armFailure(point, 1, 1, 0);

        verifySimulatedFailure(
                request(token.rawToken(), "worker-01"),
                point
        );

        assertCompleteRollback(token.tokenId());
    }


    // ==========================================
    // Test 3
    // ==========================================

    @Test
    void shouldRollbackWhenCredentialIssuanceFails() {

        var token = issueToken();

        var point =
                FailurePoint.BEFORE_CREDENTIAL_ISSUANCE;

        armFailure(point, 1, 1, 0);

        verifySimulatedFailure(
                request(token.rawToken(), "worker-01"),
                point
        );

        assertCompleteRollback(token.tokenId());
    }


    // ==========================================
    // Test 4
    // ==========================================

    @Test
    void shouldRollbackAllCompletedDatabaseWrites() {

        var token = issueToken();

        var point =
                FailurePoint.AFTER_CREDENTIAL_ISSUANCE;

        armFailure(point, 1, 1, 1);

        verifySimulatedFailure(
                request(token.rawToken(), "worker-01"),
                point
        );

        assertCompleteRollback(token.tokenId());
    }


    // ==========================================
    // Test 5
    // ==========================================

    @Test
    void shouldRollbackWhenResponsePreparationFails() {

        var token = issueToken();

        armFailure(
                FailurePoint.INVALID_CREDENTIAL_RESPONSE,
                1,
                1,
                1
        );

        assertThrows(
                NullPointerException.class,
                () -> registrationService.register(
                        request(
                                token.rawToken(),
                                "worker-01"
                        )
                )
        );

        assertCompleteRollback(token.tokenId());
    }


    // ==========================================
    // Test 6
    // ==========================================

    @Test
    void shouldAllowRegistrationRetryAfterRollback() {

        var token = issueToken();

        var point =
                FailurePoint.BEFORE_CREDENTIAL_ISSUANCE;

        armFailure(point, 1, 1, 0);

        var registrationRequest = request(
                token.rawToken(),
                "worker-01"
        );

        verifySimulatedFailure(
                registrationRequest,
                point
        );

        assertCompleteRollback(token.tokenId());

        // The failure plan is consumed automatically.
        // The second attempt uses the real implementation.

        var response =
                registrationService.register(
                        registrationRequest
                );

        assertNotNull(response.nodeId());

        assertEquals(
                "worker-01",
                response.nodeName()
        );

        assertDatabaseState(1, 1, 1);
    }


    // ==========================================
    // Test 7
    // ==========================================

    @Test
    void shouldPreservePreviouslyCommittedRegistration() {

        var firstToken = issueToken();

        var firstResponse =
                registrationService.register(
                        request(
                                firstToken.rawToken(),
                                "worker-01"
                        )
                );

        assertDatabaseState(1, 1, 1);

        var secondToken = issueToken();

        var point =
                FailurePoint.AFTER_CREDENTIAL_ISSUANCE;

        armFailure(point, 2, 2, 2);

        verifySimulatedFailure(
                request(
                        secondToken.rawToken(),
                        "worker-02"
                ),
                point
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertDatabaseState(1, 1, 1);

        UUID remainingNodeId =
                jdbcTemplate.queryForObject(
                        "SELECT id FROM nodes",
                        UUID.class
                );

        assertEquals(
                firstResponse.nodeId(),
                remainingNodeId
        );

        assertTokenRemainsUsable(
                secondToken.tokenId()
        );
    }
}
