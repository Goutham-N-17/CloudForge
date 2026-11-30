
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.config.SecurityProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for CloudForge enrollment token services.
 *
 * Tests business logic using mocked persistence
 * dependencies and real entity lifecycle operations.
 *
 * Transaction proxies and actual database locks
 * are verified separately through integration tests.
 */
class EnrollmentTokenServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-11-28T12:00:00.123456789Z");

    private static final Instant STORED_NOW =
            NOW.truncatedTo(ChronoUnit.MICROS);

    // Public deterministic fixture, not a real credential.
    private static final String RAW_TOKEN =
            "A".repeat(43);

    private EnrollmentTokenRepository repository;

    private SecretGenerator generator;

    private SecretHasher hasher;

    private Clock clock;

    private EntityManager entityManager;

    private EnrollmentTokenService service;

    private String tokenHash;


    // ==========================================
    // Test initialization
    // ==========================================

    @BeforeEach
    void setUp() {

        repository =
                mock(EnrollmentTokenRepository.class);

        generator =
                mock(SecretGenerator.class);

        entityManager =
                mock(EntityManager.class);

        clock =
                mock(Clock.class);

        hasher =
                new SecretHasher();

        SecurityProperties properties =
                new SecurityProperties(

                        new SecurityProperties.Enrollment(
                                15,
                                1,
                                60
                        ),

                        new SecurityProperties.Credential(
                                60
                        )
                );

        when(clock.instant())
                .thenReturn(NOW);

        when(generator.generateSecret())
                .thenReturn(RAW_TOKEN);

        tokenHash = hasher.hash(RAW_TOKEN);

        service = new EnrollmentTokenService(
                repository,
                generator,
                hasher,
                properties,
                clock
        );

        ReflectionTestUtils.setField(
                service,
                "entityManager",
                entityManager
        );
    }


    // ==========================================
    // Test fixture helpers
    // ==========================================

    private EnrollmentToken createToken(
            Instant createdAt,
            Instant expiresAt
    ) {

        EnrollmentToken token =
                new EnrollmentToken(
                        tokenHash,
                        "Unit test token",
                        createdAt,
                        expiresAt
                );

        ReflectionTestUtils.setField(
                token,
                "id",
                UUID.randomUUID()
        );

        return token;
    }


    private EnrollmentToken usableToken() {

        return createToken(
                STORED_NOW.minusSeconds(60),
                STORED_NOW.plusSeconds(600)
        );
    }


    private Node createNode() {

        Node node = mock(Node.class);

        when(node.getId())
                .thenReturn(UUID.randomUUID());

        return node;
    }


    private void simulateSuccessfulSave() {

        when(repository.saveAndFlush(
                any(EnrollmentToken.class)
        )).thenAnswer(invocation -> {

            EnrollmentToken token =
                    invocation.getArgument(0);

            ReflectionTestUtils.setField(
                    token,
                    "id",
                    UUID.randomUUID()
            );

            return token;
        });
    }


    private void mockHashLookup(
            EnrollmentToken token
    ) {

        when(repository.findByHashForUpdate(
                tokenHash
        )).thenReturn(Optional.of(token));
    }


    private void mockIdLookup(
            EnrollmentToken token
    ) {

        when(repository.findByIdForUpdate(
                token.getId()
        )).thenReturn(Optional.of(token));
    }


    private void mockManagedEntities(
            EnrollmentToken token,
            Node node
    ) {

        when(entityManager.contains(token))
                .thenReturn(true);

        when(entityManager.contains(node))
                .thenReturn(true);

        when(entityManager.getLockMode(token))
                .thenReturn(
                        LockModeType.PESSIMISTIC_WRITE
                );
    }


    // ==========================================
    // 1. Token issuance
    // ==========================================

    @Test
    void shouldIssueTokenUsingDefaultLifetime() {

        simulateSuccessfulSave();

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "  Local worker enrollment  ",
                        null
                );

        assertNotNull(issued.tokenId());

        assertTrue(
                RAW_TOKEN.equals(issued.rawToken())
        );

        assertEquals(
                STORED_NOW,
                issued.createdAt()
        );

        assertEquals(
                STORED_NOW.plus(Duration.ofMinutes(15)),
                issued.expiresAt()
        );

        ArgumentCaptor<EnrollmentToken> captor =
                ArgumentCaptor.forClass(
                        EnrollmentToken.class
                );

        verify(repository)
                .saveAndFlush(captor.capture());

        EnrollmentToken persisted =
                captor.getValue();

        assertEquals(
                issued.tokenId(),
                persisted.getId()
        );

        assertEquals(
                "Local worker enrollment",
                persisted.getDescription()
        );

        assertTrue(
                tokenHash.equals(
                        persisted.getTokenHash()
                )
        );

        assertFalse(
                RAW_TOKEN.equals(
                        persisted.getTokenHash()
                )
        );

        assertFalse(persisted.isConsumed());

        assertFalse(persisted.isRevoked());

        verify(generator).generateSecret();
    }


    @ParameterizedTest
    @ValueSource(ints = {1, 30, 60})
    void shouldAcceptAllowedLifetime(int minutes) {

        simulateSuccessfulSave();

        IssuedEnrollmentToken issued =
                service.issueToken(
                        null,
                        Duration.ofMinutes(minutes)
                );

        assertEquals(
                Duration.ofMinutes(minutes),

                Duration.between(
                        issued.createdAt(),
                        issued.expiresAt()
                )
        );
    }


    static Stream<Duration> invalidLifetimes() {

        return Stream.of(
                Duration.ZERO,
                Duration.ofMinutes(-1),
                Duration.ofSeconds(59),
                Duration.ofSeconds(3601),
                Duration.ofMinutes(60).plusNanos(1)
        );
    }


    @ParameterizedTest
    @MethodSource("invalidLifetimes")
    void shouldRejectInvalidLifetime(
            Duration lifetime
    ) {

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.issueToken(
                                null,
                                lifetime
                        )
                );

        assertEquals(
                Reason.INVALID_LIFETIME,
                exception.getReason()
        );

        verifyNoInteractions(repository);

        verifyNoInteractions(generator);
    }


    @Test
    void shouldRejectExcessivelyLongDescription() {

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.issueToken(
                                "x".repeat(256),
                                null
                        )
                );

        assertEquals(
                Reason.INVALID_DESCRIPTION,
                exception.getReason()
        );

        verifyNoInteractions(repository);

        verifyNoInteractions(generator);
    }


    @Test
    void shouldNormalizeBlankDescriptionToNull() {

        simulateSuccessfulSave();

        service.issueToken("   \t   ", null);

        ArgumentCaptor<EnrollmentToken> captor =
                ArgumentCaptor.forClass(
                        EnrollmentToken.class
                );

        verify(repository)
                .saveAndFlush(captor.capture());

        assertNull(
                captor.getValue().getDescription()
        );
    }


    @Test
    void shouldAcceptMaximumDescriptionLength() {

        simulateSuccessfulSave();

        String description = "x".repeat(255);

        service.issueToken(description, null);

        ArgumentCaptor<EnrollmentToken> captor =
                ArgumentCaptor.forClass(
                        EnrollmentToken.class
                );

        verify(repository)
                .saveAndFlush(captor.capture());

        assertEquals(
                description,
                captor.getValue().getDescription()
        );
    }


    @Test
    void shouldPropagatePersistenceFailure() {

        when(repository.saveAndFlush(
                any(EnrollmentToken.class)
        )).thenThrow(
                new DataIntegrityViolationException(
                        "Simulated persistence failure"
                )
        );

        assertThrows(
                DataIntegrityViolationException.class,

                () -> service.issueToken(
                        null,
                        null
                )
        );

        verify(repository, times(1))
                .saveAndFlush(
                        any(EnrollmentToken.class)
                );
    }


    // ==========================================
    // 2. Token validation and locking
    // ==========================================


    @Test
    void shouldLockAndReturnUsableToken() {

        EnrollmentToken token = usableToken();

        mockHashLookup(token);

        EnrollmentToken result =
                service.lockUsableToken(RAW_TOKEN);

        assertSame(token, result);

        InOrder order =
                inOrder(
                        repository,
                        entityManager,
                        clock
                );

        order.verify(repository)
                .findByHashForUpdate(tokenHash);

        order.verify(entityManager)
                .refresh(
                        token,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(clock)
                .instant();
    }


    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "invalid-token",
            "contains spaces"
    })
    void shouldRejectMalformedToken(
            String rawToken
    ) {

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                rawToken
                        )
                );

        assertEquals(
                Reason.INVALID_TOKEN,
                exception.getReason()
        );

        verifyNoInteractions(repository);
    }


    @Test
    void shouldRejectUnknownToken() {

        when(repository.findByHashForUpdate(
                tokenHash
        )).thenReturn(Optional.empty());

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                RAW_TOKEN
                        )
                );

        assertEquals(
                Reason.INVALID_TOKEN,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectExpiredToken() {

        EnrollmentToken token = createToken(
                STORED_NOW.minusSeconds(120),
                STORED_NOW
        );

        mockHashLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                RAW_TOKEN
                        )
                );

        assertEquals(
                Reason.TOKEN_EXPIRED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectPreviouslyConsumedToken() {

        EnrollmentToken token = usableToken();

        token.consume(
                createNode(),
                STORED_NOW
        );

        mockHashLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                RAW_TOKEN
                        )
                );

        assertEquals(
                Reason.TOKEN_CONSUMED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectRevokedToken() {

        EnrollmentToken token = usableToken();

        token.revoke(STORED_NOW);

        mockHashLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                RAW_TOKEN
                        )
                );

        assertEquals(
                Reason.TOKEN_REVOKED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectFutureDatedToken() {

        EnrollmentToken token = createToken(
                STORED_NOW.plusSeconds(60),
                STORED_NOW.plusSeconds(600)
        );

        mockHashLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                RAW_TOKEN
                        )
                );

        assertEquals(
                Reason.INVALID_TOKEN,
                exception.getReason()
        );
    }


    // ==========================================
    // 3. Token consumption
    // ==========================================

    @Test
    void shouldConsumeManagedLockedToken() {

        EnrollmentToken token = usableToken();

        Node node = createNode();

        mockManagedEntities(token, node);

        service.consumeLockedToken(token, node);

        assertTrue(token.isConsumed());

        assertSame(
                node,
                token.getConsumedByNode()
        );

        assertEquals(
                STORED_NOW,
                token.getConsumedAt()
        );

        verify(repository).flush();
    }


    @Test
    void shouldRejectTokenExpiredBeforeConsumption() {

        EnrollmentToken token = usableToken();

        Node node = createNode();

        mockManagedEntities(token, node);

        when(clock.instant())
                .thenReturn(token.getExpiresAt());

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.consumeLockedToken(
                                token,
                                node
                        )
                );

        assertEquals(
                Reason.TOKEN_EXPIRED,
                exception.getReason()
        );

        assertFalse(token.isConsumed());

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectDetachedToken() {

        EnrollmentToken token = usableToken();

        Node node = createNode();

        when(entityManager.contains(token))
                .thenReturn(false);

        assertThrows(
                IllegalStateException.class,

                () -> service.consumeLockedToken(
                        token,
                        node
                )
        );

        assertFalse(token.isConsumed());

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectTokenWithoutWriteLock() {

        EnrollmentToken token = usableToken();

        Node node = createNode();

        mockManagedEntities(token, node);

        when(entityManager.getLockMode(token))
                .thenReturn(LockModeType.NONE);

        assertThrows(
                IllegalStateException.class,

                () -> service.consumeLockedToken(
                        token,
                        node
                )
        );

        assertFalse(token.isConsumed());

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectDetachedNode() {

        EnrollmentToken token = usableToken();

        Node node = createNode();

        mockManagedEntities(token, node);

        when(entityManager.contains(node))
                .thenReturn(false);

        assertThrows(
                IllegalStateException.class,

                () -> service.consumeLockedToken(
                        token,
                        node
                )
        );

        assertFalse(token.isConsumed());

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectRepeatedConsumption() {

        EnrollmentToken token = usableToken();

        Node originalNode = createNode();

        Node secondNode = createNode();

        token.consume(
                originalNode,
                STORED_NOW.minusSeconds(10)
        );

        mockManagedEntities(token, secondNode);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.consumeLockedToken(
                                token,
                                secondNode
                        )
                );

        assertEquals(
                Reason.TOKEN_CONSUMED,
                exception.getReason()
        );

        assertSame(
                originalNode,
                token.getConsumedByNode()
        );

        verify(repository, never()).flush();
    }


    // ==========================================
    // 4. Token revocation
    // ==========================================

    @Test
    void shouldRevokeUnusedToken() {

        EnrollmentToken token = usableToken();

        mockIdLookup(token);

        service.revokeToken(token.getId());

        assertTrue(token.isRevoked());

        assertEquals(
                STORED_NOW,
                token.getRevokedAt()
        );

        assertFalse(token.isConsumed());

        verify(repository).flush();
    }


    @Test
    void shouldRevokeExpiredUnusedToken() {

        EnrollmentToken token = createToken(
                STORED_NOW.minusSeconds(120),
                STORED_NOW.minusSeconds(60)
        );

        mockIdLookup(token);

        service.revokeToken(token.getId());

        assertTrue(token.isRevoked());

        verify(repository).flush();
    }


    @Test
    void shouldPreserveOriginalRevocationTimestamp() {

        EnrollmentToken token = usableToken();

        Instant originalRevocation =
                STORED_NOW.minusSeconds(10);

        token.revoke(originalRevocation);

        mockIdLookup(token);

        service.revokeToken(token.getId());

        assertEquals(
                originalRevocation,
                token.getRevokedAt()
        );

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectRevocationOfConsumedToken() {

        EnrollmentToken token = usableToken();

        token.consume(
                createNode(),
                STORED_NOW
        );

        mockIdLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.revokeToken(
                                token.getId()
                        )
                );

        assertEquals(
                Reason.REVOCATION_NOT_ALLOWED,
                exception.getReason()
        );

        assertFalse(token.isRevoked());

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectUnknownTokenId() {

        UUID unknownId = UUID.randomUUID();

        when(repository.findByIdForUpdate(
                unknownId
        )).thenReturn(Optional.empty());

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.revokeToken(
                                unknownId
                        )
                );

        assertEquals(
                Reason.TOKEN_NOT_FOUND,
                exception.getReason()
        );

        verify(repository, never()).flush();
    }


    @Test
    void shouldRejectNullTokenId() {

        assertThrows(
                NullPointerException.class,

                () -> service.revokeToken(null)
        );

        verifyNoInteractions(repository);
    }


    @Test
    void shouldRejectRevocationBeforeCreation() {

        EnrollmentToken token = createToken(
                STORED_NOW.plusSeconds(60),
                STORED_NOW.plusSeconds(600)
        );

        mockIdLookup(token);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.revokeToken(
                                token.getId()
                        )
                );

        assertEquals(
                Reason.REVOCATION_NOT_ALLOWED,
                exception.getReason()
        );

        assertFalse(token.isRevoked());

        verify(repository, never()).flush();
    }
}
