package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.service.CommandResultAuthenticator;
import com.cloudforge.controlplane.command.service.CommandResultTransaction;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.aop.support.AopUtils;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.springframework.transaction.IllegalTransactionStateException;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultTransactionIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Additional production dependencies
    // ========================================================

    @Autowired
    private CommandResultTransaction resultTransaction;

    @Autowired
    private CommandResultAuthenticator resultAuthenticator;

    @MockitoSpyBean
    private CommandLifecycleCoordinator coordinatorSpy;

    // ========================================================
    // B. Controlled failure exception
    // ========================================================

    private static final class InjectedCommitFailure
            extends RuntimeException {

        private InjectedCommitFailure() {

            super("Intentional integration test commit failure");
        }
    }

    // ========================================================
    // C. Request helper
    // ========================================================

    private CommandResultRequest outcomeRequest(
            ClaimedFixture fixture,
            boolean successful
    ) {

        return successful

                ? successRequest(fixture)

                : failedRequest(fixture);
    }

    // ========================================================
    // D. Persisted state verification
    // ========================================================

    private void assertClaimedStateUnchanged(
            ClaimedFixture fixture,
            Command originalCommand,
            CommandAttempt originalAttempt
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.CLAIMED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        originalCommand.getVersion(),
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalAttempt.getVersion(),
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        originalCommand.getUpdatedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getUpdatedAt(),
                        attempt.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalCommand.getAvailableAt(),
                        command.getAvailableAt()
                ),

                () -> assertEquals(
                        originalCommand.getAttemptCount(),
                        command.getAttemptCount()
                ),

                () -> assertNull(
                        command.getCompletedAt()
                ),

                () -> assertNull(
                        attempt.getFinishedAt()
                ),

                () -> assertNull(
                        attempt.getResult()
                ),

                () -> assertNull(
                        attempt.getErrorCode()
                ),

                () -> assertNull(
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    private void assertCommittedOutcome(
            ClaimedFixture fixture,
            boolean successful
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        successful
                                ? CommandStatus.SUCCEEDED
                                : CommandStatus.FAILED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        successful
                                ? CommandAttemptStatus.SUCCEEDED
                                : CommandAttemptStatus.FAILED,
                        attempt.getStatus()
                ),

                () -> assertNotNull(
                        command.getCompletedAt()
                ),

                () -> assertNotNull(
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        command.getCompletedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    // ========================================================
    // E. Spring transactional proxy verification — 1 test
    // ========================================================

    @Test
    void shouldUseRealSpringTransactionalProxies() {

        assertAll(
                () -> assertTrue(
                        AopUtils.isAopProxy(resultService)
                ),

                () -> assertTrue(
                        AopUtils.isAopProxy(resultTransaction)
                ),

                () -> assertTrue(
                        AopUtils.isAopProxy(resultAuthenticator)
                ),

                () -> assertFalse(
                        TransactionSynchronizationManager
                                .isActualTransactionActive()
                )
        );
    }

    // ========================================================
    // F. NEVER propagation enforcement — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectResultFacadeInsideExistingTransaction(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        assertThrows(
                IllegalTransactionStateException.class,

                () -> inTransaction(() -> {

                    assertTrue(
                            TransactionSynchronizationManager
                                    .isActualTransactionActive()
                    );

                    return report(fixture, request);
                })
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertClaimedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // G. MANDATORY propagation enforcement — 1 test
    // ========================================================

    @Test
    void shouldRejectAuthenticatorWithoutActiveTransaction() {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertThrows(
                IllegalTransactionStateException.class,

                () -> resultAuthenticator.authenticateForResult(
                        fixture.node().nodeId(),
                        fixture.node().rawCredential(),
                        successRequest(fixture)
                )
        );

        assertClaimedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // H. REQUIRES_NEW transaction independence — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreserveInnerCommitAfterOuterRollback(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        clock.advance(Duration.ofSeconds(5));

        AtomicReference<CommandResultResponse> response =
                new AtomicReference<>();

        transaction.executeWithoutResult(status -> {

            assertTrue(
                    TransactionSynchronizationManager
                            .isActualTransactionActive()
            );

            // Invoke the internal transaction component
            // directly to verify REQUIRES_NEW independently
            // of the public NEVER facade.

            response.set(
                    resultTransaction.reportResult(
                            fixture.node().nodeId(),
                            fixture.commandId(),
                            fixture.node().rawCredential(),
                            request
                    )
            );

            // The outer transaction must resume after
            // the independent inner transaction completes.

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

        assertNotNull(response.get());

        assertTrue(
                response.get().isNewlyAccepted()
        );

        assertCommittedOutcome(
                fixture,
                successful
        );
    }

    // ========================================================
    // I. Commit failure injection
    // ========================================================

    private void registerCommitFailure(
            ClaimedFixture fixture,
            boolean successful,
            AtomicBoolean flushedStateObserved
    ) {

        assertTrue(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertTrue(
                TransactionSynchronizationManager
                        .isSynchronizationActive()
        );

        TransactionSynchronizationManager
                .registerSynchronization(
                        new TransactionSynchronization() {

                            @Override
                            public void beforeCommit(
                                    boolean readOnly
                            ) {

                                assertFalse(readOnly);

                                String commandStatus =
                                        jdbc.queryForObject(
                                                """
                                                SELECT status
                                                FROM commands
                                                WHERE id = ?
                                                """,
                                                String.class,
                                                fixture.commandId()
                                        );

                                String attemptStatus =
                                        jdbc.queryForObject(
                                                """
                                                SELECT status
                                                FROM command_attempts
                                                WHERE id = ?
                                                """,
                                                String.class,
                                                fixture.attemptId()
                                        );

                                String expected =
                                        successful
                                                ? "SUCCEEDED"
                                                : "FAILED";

                                // Verify that both SQL updates
                                // have already reached PostgreSQL
                                // within this transaction.

                                assertEquals(
                                        expected,
                                        commandStatus
                                );

                                assertEquals(
                                        expected,
                                        attemptStatus
                                );

                                flushedStateObserved.set(true);

                                // Abort before the actual commit.
                                throw new InjectedCommitFailure();
                            }
                        }
                );
    }

    private void injectOneTimeCommitFailure(
            ClaimedFixture fixture,
            boolean successful,
            AtomicBoolean flushedStateObserved
    ) {

        AtomicBoolean armed =
                new AtomicBoolean(true);

        if (successful) {

            doAnswer(invocation -> {

                invocation.callRealMethod();

                if (armed.compareAndSet(true, false)) {

                    registerCommitFailure(
                            fixture,
                            true,
                            flushedStateObserved
                    );
                }

                return null;

            }).when(coordinatorSpy).succeed(
                    any(Command.class),
                    any(CommandAttempt.class),
                    any(JsonNode.class),
                    any(Instant.class)
            );

        } else {

            doAnswer(invocation -> {

                invocation.callRealMethod();

                if (armed.compareAndSet(true, false)) {

                    registerCommitFailure(
                            fixture,
                            false,
                            flushedStateObserved
                    );
                }

                return null;

            }).when(coordinatorSpy).fail(
                    any(Command.class),
                    any(CommandAttempt.class),
                    anyString(),
                    anyString(),
                    isNull(),
                    eq(false),
                    eq(Duration.ZERO),
                    any(Instant.class)
            );
        }
    }

    // ========================================================
    // J. Atomic database rollback — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRollBackBothEntitiesAfterFlushFailureBeforeCommit(
            boolean successful
    ) {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        AtomicBoolean flushedStateObserved =
                new AtomicBoolean(false);

        injectOneTimeCommitFailure(
                fixture,
                successful,
                flushedStateObserved
        );

        clock.advance(Duration.ofSeconds(5));

        assertThrows(
                InjectedCommitFailure.class,

                () -> report(
                        fixture,
                        request
                )
        );

        // Ensure the failure actually occurred after
        // observing both flushed database updates.

        assertTrue(
                flushedStateObserved.get(),
                "Both SQL updates must be observed before rollback"
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        // Fresh transactions must observe the original
        // claimed state, not either terminal update.

        assertClaimedStateUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );

        // The injected failure is one-time only.
        // Resubmit without executing another command attempt.

        clock.advance(Duration.ofSeconds(5));

        CommandResultResponse recovered =
                report(fixture, request);

        assertAll(
                () -> assertTrue(
                        recovered.isNewlyAccepted()
                ),

                () -> assertFalse(
                        recovered.idempotentReplay()
                ),

                () -> assertEquals(
                        originalCommand.getVersion() + 1,
                        loadCommand(fixture.commandId())
                                .getVersion()
                ),

                () -> assertEquals(
                        originalAttempt.getVersion() + 1,
                        loadAttempt(fixture.attemptId())
                                .getVersion()
                )
        );

        assertCommittedOutcome(
                fixture,
                successful
        );
    }
}