package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.command.CommandLimits;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.exception.CommandClaimException;

import com.cloudforge.controlplane.command.repository.CommandRepository;

import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.node.entity.Node;

import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandClaimTransactionTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final String CREDENTIAL =
            "synthetic-test-credential";

    private static final Instant NOW =
            Instant.parse("2026-12-11T06:00:00Z");

    private static final CommandClaimRequest REQUEST =
            new CommandClaimRequest(1L);

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private CommandClaimAuthenticator authenticator;

    private CommandClaimEligibilityPolicy eligibilityPolicy;

    private CommandRepository commandRepository;

    private CommandLeaseTokenService leaseTokenService;

    private EntityManager entityManager;

    private Clock clock;

    private Node node;

    private CommandClaimTransaction transaction;

    @BeforeEach
    void setUp() {

        authenticator =
                mock(CommandClaimAuthenticator.class);

        eligibilityPolicy =
                mock(CommandClaimEligibilityPolicy.class);

        commandRepository =
                mock(CommandRepository.class);

        entityManager =
                mock(EntityManager.class);

        clock = mock(Clock.class);

        node = mock(Node.class);

        leaseTokenService = spy(
                new CommandLeaseTokenService(
                        new SecretGenerator(),
                        new SecretHasher()
                )
        );

        transaction =
                new CommandClaimTransaction(
                        authenticator,
                        eligibilityPolicy,
                        commandRepository,
                        leaseTokenService,
                        entityManager,
                        clock
                );
    }

    private void configureAuthentication() {

        when(
                authenticator.authenticateForClaim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenReturn(node);

        when(clock.instant())
                .thenReturn(NOW);
    }

    private Command newCommand(
            UUID targetNodeId,
            Instant expiresAt
    ) {

        return Command.createPending(

                COMMAND_ID,

                targetNodeId,

                CommandType.NO_OP,

                MAPPER.createObjectNode()
                        .put("message", "test-command"),

                CommandLimits.PAYLOAD_VERSION_1,

                UUID.randomUUID(),

                CommandLimits.DEFAULT_PRIORITY,

                CommandLimits.DEFAULT_MAX_ATTEMPTS,

                NOW.minusSeconds(10),

                expiresAt,

                NOW.minusSeconds(10)
        );
    }

    private Command configureCandidate() {

        return configureCandidate(
                NODE_ID,
                NOW.plusSeconds(300)
        );
    }

    private Command configureCandidate(
            UUID targetNodeId,
            Instant expiresAt
    ) {

        configureAuthentication();

        Command command =
                newCommand(
                        targetNodeId,
                        expiresAt
                );

        when(
                commandRepository
                        .findNextClaimableCommandIdForUpdate(
                                NODE_ID,
                                NOW,
                                true
                        )
        ).thenReturn(Optional.of(COMMAND_ID));

        when(
                commandRepository.findByIdForUpdate(
                        COMMAND_ID
                )
        ).thenReturn(Optional.of(command));

        when(node.getRegistrationEpoch())
                .thenReturn(1L);

        return command;
    }

    private Optional<CommandClaimResponse> claim() {

        return transaction.claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );
    }

    private CommandAttempt capturePersistedAttempt() {

        ArgumentCaptor<CommandAttempt> captor =
                ArgumentCaptor.forClass(
                        CommandAttempt.class
                );

        verify(entityManager).persist(
                captor.capture()
        );

        return captor.getValue();
    }

    private void verifyNoAttemptPersistence() {

        verify(entityManager, never())
                .persist(any());

        verify(entityManager, never())
                .flush();
    }

    // ========================================================
    // B. Successful allocation
    // ========================================================

    @Test
    void shouldAllocatePendingCommand() {

        Command command = configureCandidate();

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                COMMAND_ID,
                response.commandId()
        );

        assertEquals(
                NODE_ID,
                response.nodeId()
        );

        assertEquals(1, response.attemptNumber());

        assertEquals(1L, response.registrationEpoch());

        assertEquals(
                CommandType.NO_OP,
                response.commandType()
        );

        verify(entityManager).flush();
    }

    @Test
    void shouldPersistMatchingExecutionAttempt() {

        configureCandidate();

        CommandClaimResponse response =
                claim().orElseThrow();

        CommandAttempt attempt =
                capturePersistedAttempt();

        assertEquals(
                response.attemptId(),
                attempt.getId()
        );

        assertEquals(
                COMMAND_ID,
                attempt.getCommandId()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                attempt.getStatus()
        );

        assertEquals(
                response.attemptNumber(),
                attempt.getAttemptNumber()
        );

        assertEquals(
                response.registrationEpoch(),
                attempt.getRegistrationEpoch()
        );

        assertEquals(
                response.claimedAt(),
                attempt.getClaimedAt()
        );

        assertEquals(
                response.leaseExpiresAt(),
                attempt.getLeaseExpiresAt()
        );
    }

    @Test
    void shouldPersistHashInsteadOfRawLeaseToken() {

        configureCandidate();

        CommandClaimResponse response =
                claim().orElseThrow();

        CommandAttempt attempt =
                capturePersistedAttempt();

        assertNotEquals(
                response.leaseToken(),
                attempt.getLeaseTokenHash()
        );

        assertEquals(
                CommandLimits.LEASE_TOKEN_HASH_LENGTH,
                attempt.getLeaseTokenHash().length()
        );

        assertTrue(
                leaseTokenService.matches(
                        response.leaseToken(),
                        attempt.getLeaseTokenHash()
                )
        );
    }

    @Test
    void shouldPreserveCommandPayloadAndMetadata() {

        Command command = configureCandidate();

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                command.getPayload(),
                response.payload()
        );

        assertEquals(
                command.getPayloadVersion(),
                response.payloadVersion()
        );

        assertEquals(
                command.getMaxAttempts(),
                response.maxAttempts()
        );

        assertEquals(
                command.getExpiresAt(),
                response.commandExpiresAt()
        );
    }

    @Test
    void shouldUseDefaultLeaseDuration() {

        configureCandidate();

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                NOW.plus(
                        CommandLimits.DEFAULT_LEASE_DURATION
                ),
                response.leaseExpiresAt()
        );
    }

    @Test
    void shouldCapLeaseAtCommandExpiration() {

        Instant deadline =
                NOW.plusSeconds(5);

        configureCandidate(
                NODE_ID,
                deadline
        );

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                deadline,
                response.leaseExpiresAt()
        );
    }

    @Test
    void shouldUseAuthoritativeRegistrationEpoch() {

        configureCandidate();

        when(node.getRegistrationEpoch())
                .thenReturn(3L);

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                3L,
                response.registrationEpoch()
        );

        assertEquals(
                3L,
                capturePersistedAttempt()
                        .getRegistrationEpoch()
        );
    }

    // ========================================================
    // C. Ordering and persistence behavior
    // ========================================================

    @Test
    void shouldPreserveAllocationOperationOrder() {

        Command command = configureCandidate();

        claim().orElseThrow();

        InOrder order = inOrder(
                authenticator,
                eligibilityPolicy,
                commandRepository,
                entityManager,
                leaseTokenService
        );

        order.verify(authenticator)
                .authenticateForClaim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                );

        order.verify(eligibilityPolicy)
                .validatePollingEligibility(
                        node,
                        NOW
                );

        order.verify(commandRepository)
                .findNextClaimableCommandIdForUpdate(
                        NODE_ID,
                        NOW,
                        true
                );

        order.verify(commandRepository)
                .findByIdForUpdate(COMMAND_ID);

        order.verify(entityManager)
                .refresh(
                        command,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(eligibilityPolicy)
                .validateCommandEligibility(
                        node,
                        CommandType.NO_OP,
                        NOW
                );

        order.verify(leaseTokenService)
                .generate();

        order.verify(eligibilityPolicy)
                .validateCommandEligibility(
                        node,
                        CommandType.NO_OP,
                        NOW
                );

        order.verify(entityManager)
                .persist(any(CommandAttempt.class));

        order.verify(entityManager)
                .flush();
    }

    @Test
    void shouldUseDirtyCheckingForManagedCommand() {

        configureCandidate();

        claim().orElseThrow();

        verify(commandRepository, never())
                .save(any(Command.class));

        verify(entityManager)
                .persist(any(CommandAttempt.class));

        verify(entityManager).flush();
    }

    // ========================================================
    // D. Authentication and eligibility failures
    // ========================================================

    @Test
    void shouldRejectAuthenticationFailureBeforeSelection() {

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        when(
                authenticator.authenticateForClaim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        AuthenticationException.class,
                        this::claim
                )
        );

        verifyNoInteractions(
                eligibilityPolicy,
                commandRepository,
                entityManager,
                leaseTokenService,
                clock
        );
    }

    @Test
    void shouldRejectIneligibleNodeBeforeSelection() {

        configureAuthentication();

        CommandClaimException failure =
                new CommandClaimException(
                        CommandClaimException.Reason
                                .NODE_HEARTBEAT_STALE
                );

        doThrow(failure)
                .when(eligibilityPolicy)
                .validatePollingEligibility(
                        node,
                        NOW
                );

        assertSame(
                failure,
                assertThrows(
                        CommandClaimException.class,
                        this::claim
                )
        );

        verifyNoInteractions(
                commandRepository,
                entityManager,
                leaseTokenService
        );
    }

    @Test
    void shouldRejectSelectedCommandEligibilityFailure() {

        Command command = configureCandidate();

        CommandClaimException failure =
                new CommandClaimException(
                        CommandClaimException.Reason
                                .NODE_NOT_ELIGIBLE
                );

        doThrow(failure)
                .when(eligibilityPolicy)
                .validateCommandEligibility(
                        node,
                        CommandType.NO_OP,
                        NOW
                );

        assertSame(
                failure,
                assertThrows(
                        CommandClaimException.class,
                        this::claim
                )
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        verifyNoInteractions(leaseTokenService);

        verifyNoAttemptPersistence();
    }

    // ========================================================
    // E. Candidate selection behavior
    // ========================================================

    @Test
    void shouldReturnEmptyWhenNoCandidateExists() {

        configureAuthentication();

        when(
                commandRepository
                        .findNextClaimableCommandIdForUpdate(
                                NODE_ID,
                                NOW,
                                true
                        )
        ).thenReturn(Optional.empty());

        assertTrue(claim().isEmpty());

        verify(commandRepository, never())
                .findByIdForUpdate(any());

        verifyNoInteractions(
                entityManager,
                leaseTokenService
        );
    }

    @Test
    void shouldRejectDisappearingSelectedCommand() {

        configureAuthentication();

        when(
                commandRepository
                        .findNextClaimableCommandIdForUpdate(
                                NODE_ID,
                                NOW,
                                true
                        )
        ).thenReturn(Optional.of(COMMAND_ID));

        when(
                commandRepository.findByIdForUpdate(
                        COMMAND_ID
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                this::claim
        );

        verifyNoInteractions(
                entityManager,
                leaseTokenService
        );
    }

    @Test
    void shouldRejectCommandOwnedByAnotherNode() {

        Command command =
                configureCandidate(
                        UUID.randomUUID(),
                        NOW.plusSeconds(300)
                );

        assertThrows(
                IllegalStateException.class,
                this::claim
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        verifyNoInteractions(leaseTokenService);

        verifyNoAttemptPersistence();
    }

    // ========================================================
    // F. Timestamp and expiration boundaries
    // ========================================================

    @Test
    void shouldUseLatestAllocationTimestamp() {

        configureCandidate();

        Instant validationTime =
                NOW.plusSeconds(1);

        Instant allocationTime =
                NOW.plusSeconds(2);

        when(clock.instant())
                .thenReturn(
                        NOW,
                        validationTime,
                        allocationTime
                );

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                allocationTime,
                response.claimedAt()
        );

        assertEquals(
                allocationTime.plus(
                        CommandLimits.DEFAULT_LEASE_DURATION
                ),
                response.leaseExpiresAt()
        );
    }

    @Test
    void shouldNormalizeTimestampToMicrosecondPrecision() {

        configureCandidate();

        when(clock.instant())
                .thenReturn(NOW.plusNanos(999));

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                NOW,
                response.claimedAt()
        );
    }

    @Test
    void shouldRejectExpirationAfterCandidateSelection() {

        Instant deadline =
                NOW.plusSeconds(1);

        Command command =
                configureCandidate(
                        NODE_ID,
                        deadline
                );

        when(clock.instant())
                .thenReturn(
                        NOW,
                        deadline
                );

        assertTrue(claim().isEmpty());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(0, command.getAttemptCount());

        verifyNoInteractions(leaseTokenService);

        verifyNoAttemptPersistence();
    }

    @Test
    void shouldRejectExpirationDuringTokenGeneration() {

        Instant deadline =
                NOW.plusSeconds(2);

        Command command =
                configureCandidate(
                        NODE_ID,
                        deadline
                );

        when(clock.instant())
                .thenReturn(
                        NOW,
                        NOW.plusSeconds(1),
                        deadline
                );

        assertTrue(claim().isEmpty());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(0, command.getAttemptCount());

        verify(leaseTokenService).generate();

        verifyNoAttemptPersistence();
    }

    @Test
    void shouldAllowClaimImmediatelyBeforeExpiration() {

        Instant deadline =
                NOW.plusSeconds(1);

        configureCandidate(
                NODE_ID,
                deadline
        );

        Instant allocationTime =
                deadline.minusNanos(1_000);

        when(clock.instant())
                .thenReturn(
                        NOW,
                        NOW,
                        allocationTime
                );

        CommandClaimResponse response =
                claim().orElseThrow();

        assertEquals(
                allocationTime,
                response.claimedAt()
        );

        assertEquals(
                deadline,
                response.leaseExpiresAt()
        );
    }

    @Test
    void shouldRejectBackwardsClockAfterSelection() {

        Command command = configureCandidate();

        when(clock.instant())
                .thenReturn(
                        NOW,
                        NOW.minusSeconds(1)
                );

        assertThrows(
                IllegalStateException.class,
                this::claim
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        verifyNoInteractions(leaseTokenService);

        verifyNoAttemptPersistence();
    }

    @Test
    void shouldRejectBackwardsClockDuringTokenGeneration() {

        Command command = configureCandidate();

        when(clock.instant())
                .thenReturn(
                        NOW,
                        NOW.plusSeconds(2),
                        NOW.plusSeconds(1)
                );

        assertThrows(
                IllegalStateException.class,
                this::claim
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        verify(leaseTokenService).generate();

        verifyNoAttemptPersistence();
    }

    @Test
    void shouldRevalidateNodeAtFinalAllocationTime() {

        Command command = configureCandidate();

        Instant allocationTime =
                NOW.plusSeconds(2);

        when(clock.instant())
                .thenReturn(
                        NOW,
                        NOW.plusSeconds(1),
                        allocationTime
                );

        doThrow(
                new CommandClaimException(
                        CommandClaimException.Reason
                                .NODE_HEARTBEAT_STALE
                )
        ).when(eligibilityPolicy)
                .validateCommandEligibility(
                        node,
                        CommandType.NO_OP,
                        allocationTime
                );

        assertThrows(
                CommandClaimException.class,
                this::claim
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        verifyNoAttemptPersistence();
    }

    // ========================================================
    // G. Infrastructure failures
    // ========================================================

    @Test
    void shouldPropagateLeaseGenerationFailure() {

        Command command = configureCandidate();

        IllegalStateException failure =
                new IllegalStateException(
                        "Token generation failed"
                );

        doThrow(failure)
                .when(leaseTokenService)
                .generate();

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        this::claim
                )
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(0, command.getAttemptCount());

        verifyNoAttemptPersistence();
    }

    @Test
    void shouldPropagateAttemptPersistenceFailure() {

        configureCandidate();

        PersistenceException failure =
                new PersistenceException(
                        "Attempt insertion failed"
                );

        doThrow(failure)
                .when(entityManager)
                .persist(any(CommandAttempt.class));

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        this::claim
                )
        );

        verify(entityManager, never()).flush();
    }

    @Test
    void shouldPropagateFlushFailureWithoutRetrying() {

        configureCandidate();

        PersistenceException failure =
                new PersistenceException(
                        "Database flush failed"
                );

        doThrow(failure)
                .when(entityManager)
                .flush();

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        this::claim
                )
        );

        verify(entityManager, times(1))
                .persist(any(CommandAttempt.class));

        verify(entityManager, times(1))
                .flush();

        verify(leaseTokenService, times(1))
                .generate();
    }

    // ========================================================
    // H. Transaction declaration
    // ========================================================

    @Test
    void shouldDeclareIndependentReadCommittedTransaction()
            throws Exception {

        Transactional annotation =
                CommandClaimTransaction.class
                        .getMethod(
                                "claim",
                                UUID.class,
                                String.class,
                                CommandClaimRequest.class
                        )
                        .getAnnotation(
                                Transactional.class
                        );

        assertNotNull(annotation);

        assertEquals(
                Propagation.REQUIRES_NEW,
                annotation.propagation()
        );

        assertEquals(
                Isolation.READ_COMMITTED,
                annotation.isolation()
        );

        assertFalse(annotation.readOnly());
    }
}