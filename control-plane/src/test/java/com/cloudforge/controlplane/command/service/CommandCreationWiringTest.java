package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.validation.CommandIdempotencyValidator;
import com.cloudforge.controlplane.command.validation.CommandPayloadValidator;

import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies Spring dependency integration and
 * transactional boundaries for command creation.
 */
@SpringBootTest
@ActiveProfiles("test")
class CommandCreationWiringTest {

    @Autowired
    private CommandCreationService creationService;

    @Autowired
    private CommandCreationTransaction creationTransaction;

    @Autowired
    private CommandPayloadValidator payloadValidator;

    @Autowired
    private CommandNodeEligibilityPolicy eligibilityPolicy;

    @Autowired
    private CommandIdempotencyValidator idempotencyValidator;

    @Autowired
    private CommandRepository commandRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // ========================================================
    // A. Dependency integration
    // ========================================================

    @Test
    void shouldInjectAllCommandCreationComponents() {

        assertAll(

                () -> assertNotNull(creationService),

                () -> assertNotNull(creationTransaction),

                () -> assertNotNull(payloadValidator),

                () -> assertNotNull(eligibilityPolicy),

                () -> assertNotNull(idempotencyValidator),

                () -> assertNotNull(commandRepository),

                () -> assertNotNull(nodeRepository),

                () -> assertNotNull(entityManager),

                () -> assertNotNull(objectMapper),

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
    // B. Transactional proxy verification
    // ========================================================

    @Test
    void shouldProxyPublicCreationService() {

        assertTrue(
                AopUtils.isAopProxy(creationService)
        );
    }

    @Test
    void shouldProxyInternalCreationTransaction() {

        assertTrue(
                AopUtils.isAopProxy(creationTransaction)
        );
    }

    @Test
    void shouldUseSeparateServiceAndTransactionComponents() {

        assertNotSame(
                creationService,
                creationTransaction
        );

        assertEquals(
                CommandCreationService.class,
                AopUtils.getTargetClass(creationService)
        );

        assertEquals(
                CommandCreationTransaction.class,
                AopUtils.getTargetClass(creationTransaction)
        );
    }

    // ========================================================
    // C. Database safety
    // ========================================================

    @Test
    void shouldConnectToTestDatabase() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        String databaseName = transaction.execute(
                status -> (String) entityManager
                        .createNativeQuery(
                                "SELECT current_database()"
                        )
                        .getSingleResult()
        );

        assertEquals(
                "cloudforge_test",
                databaseName
        );
    }

    // ========================================================
    // D. Public transaction boundary
    // ========================================================

    @Test
    void shouldRejectCreationInsideExistingTransaction() {

        CommandCreationRequest request = validRequest(
                UUID.randomUUID()
        );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> creationService.create(request)
            );

            status.setRollbackOnly();
        });

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    @Test
    void shouldRejectInvalidPayloadBeforeCreation() {

        UUID key = UUID.randomUUID();

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        UUID.randomUUID(),
                        CommandType.NO_OP,
                        objectMapper.createObjectNode()
                                .put("unsupported", true),
                        key
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> creationService.create(request)
        );

        assertFalse(
                commandRepository.existsByIdempotencyKey(key)
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    // ========================================================
    // E. Transaction failure verification
    // ========================================================

    @Test
    void shouldRejectMissingTargetNodeWithoutPersistingCommand() {

        CommandCreationRequest request = validRequest(
                UUID.randomUUID()
        );

        CommandCreationException exception =
                assertThrows(
                        CommandCreationException.class,
                        () -> creationService.create(request)
                );

        assertEquals(
                CommandCreationException.Reason.NODE_NOT_FOUND,
                exception.getReason()
        );

        assertFalse(
                commandRepository.existsByIdempotencyKey(
                        request.idempotencyKey()
                )
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }

    @Test
    void shouldRemainUsableAfterFailedCreation() {

        CommandCreationRequest first = validRequest(
                UUID.randomUUID()
        );

        CommandCreationRequest second = validRequest(
                UUID.randomUUID()
        );

        for (CommandCreationRequest request :
                new CommandCreationRequest[] {
                        first,
                        second
                }) {

            CommandCreationException exception =
                    assertThrows(
                            CommandCreationException.class,
                            () -> creationService.create(request)
                    );

            assertEquals(
                    CommandCreationException.Reason.NODE_NOT_FOUND,
                    exception.getReason()
            );

            assertFalse(
                    commandRepository.existsByIdempotencyKey(
                            request.idempotencyKey()
                    )
            );

            assertFalse(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );
        }
    }

    // ========================================================
    // F. Test request factory
    // ========================================================

    private CommandCreationRequest validRequest(
            UUID nodeId
    ) {

        return CommandCreationRequest.withDefaults(
                nodeId,
                CommandType.NO_OP,
                objectMapper.createObjectNode()
                        .put(
                                "message",
                                "Spring integration verification"
                        ),
                UUID.randomUUID()
        );
    }
}