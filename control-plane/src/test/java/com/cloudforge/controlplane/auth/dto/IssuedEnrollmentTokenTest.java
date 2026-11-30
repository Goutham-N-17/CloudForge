
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the enrollment token issuance DTO.
 *
 * No Spring application context or database is required.
 */
class IssuedEnrollmentTokenTest {

    private final UUID tokenId =
            UUID.randomUUID();

    private final String rawToken =
            new SecretGenerator().generateSecret();

    private final Instant createdAt =
            Instant.parse("2026-11-28T12:00:00Z");

    private final Instant expiresAt =
            createdAt.plus(Duration.ofMinutes(15));


    private IssuedEnrollmentToken validToken() {

        return new IssuedEnrollmentToken(
                tokenId,
                rawToken,
                createdAt,
                expiresAt
        );
    }


    @Test
    @DisplayName("Valid issuance DTO must be constructed")
    void shouldConstructValidToken() {

        IssuedEnrollmentToken token = validToken();

        assertEquals(tokenId, token.tokenId());

        assertEquals(createdAt, token.createdAt());

        assertEquals(expiresAt, token.expiresAt());
    }


    @Test
    @DisplayName("Raw token accessor must preserve the original secret")
    void shouldPreserveRawToken() {

        IssuedEnrollmentToken token = validToken();

        assertTrue(
                rawToken.equals(token.rawToken()),
                "Raw token value was modified"
        );
    }


    @Test
    @DisplayName("String representation must redact the raw token")
    void shouldRedactRawToken() {

        String representation =
                validToken().toString();

        assertFalse(
                representation.contains(rawToken),
                "String representation exposed raw token"
        );

        assertTrue(
                representation.contains("[REDACTED]")
        );
    }


    @Test
    @DisplayName("String representation must preserve diagnostic metadata")
    void shouldPreserveDiagnosticMetadata() {

        String representation =
                validToken().toString();

        assertTrue(
                representation.contains(tokenId.toString())
        );

        assertTrue(
                representation.contains(createdAt.toString())
        );

        assertTrue(
                representation.contains(expiresAt.toString())
        );
    }


    @Test
    @DisplayName("Null token ID must be rejected")
    void shouldRejectNullTokenId() {

        assertThrows(
                NullPointerException.class,
                () -> new IssuedEnrollmentToken(
                        null,
                        rawToken,
                        createdAt,
                        expiresAt
                )
        );
    }


    @Test
    @DisplayName("Null raw token must be rejected")
    void shouldRejectNullRawToken() {

        assertThrows(
                NullPointerException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        null,
                        createdAt,
                        expiresAt
                )
        );
    }


    @Test
    @DisplayName("Null creation timestamp must be rejected")
    void shouldRejectNullCreationTime() {

        assertThrows(
                NullPointerException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        rawToken,
                        null,
                        expiresAt
                )
        );
    }


    @Test
    @DisplayName("Null expiration timestamp must be rejected")
    void shouldRejectNullExpirationTime() {

        assertThrows(
                NullPointerException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        rawToken,
                        createdAt,
                        null
                )
        );
    }


    @Test
    @DisplayName("Malformed enrollment token must be rejected")
    void shouldRejectMalformedSecret() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        "invalid-token",
                        createdAt,
                        expiresAt
                )
        );
    }


    @Test
    @DisplayName("Non-canonical Base64URL secret must be rejected")
    void shouldRejectNonCanonicalSecret() {

        String nonCanonical =
                "A".repeat(42) + "B";

        assertThrows(
                IllegalArgumentException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        nonCanonical,
                        createdAt,
                        expiresAt
                )
        );
    }


    @Test
    @DisplayName("Expiration equal to creation must be rejected")
    void shouldRejectEqualTimestamps() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        rawToken,
                        createdAt,
                        createdAt
                )
        );
    }


    @Test
    @DisplayName("Expiration before creation must be rejected")
    void shouldRejectEarlierExpiration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new IssuedEnrollmentToken(
                        tokenId,
                        rawToken,
                        createdAt,
                        createdAt.minusSeconds(1)
                )
        );
    }


    @Test
    @DisplayName("Validation exception must not expose submitted secret")
    void shouldNotExposeSecretInException() {

        String malformedSecret =
                "DEMO_SENSITIVE_INPUT_NOT_REAL";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new IssuedEnrollmentToken(
                                tokenId,
                                malformedSecret,
                                createdAt,
                                expiresAt
                        )
                );

        assertEquals(
                "Invalid enrollment token format",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains(malformedSecret)
        );
    }


    @Test
    @DisplayName("Historical issuance data must remain structurally valid")
    void shouldAcceptHistoricalIssuanceData() {

        Instant historicalCreation =
                Instant.parse("2020-01-01T00:00:00Z");

        Instant historicalExpiration =
                historicalCreation.plus(
                        Duration.ofMinutes(15)
                );

        IssuedEnrollmentToken token =
                assertDoesNotThrow(
                        () -> new IssuedEnrollmentToken(
                                tokenId,
                                rawToken,
                                historicalCreation,
                                historicalExpiration
                        )
                );

        assertEquals(
                historicalExpiration,
                token.expiresAt()
        );
    }
}
