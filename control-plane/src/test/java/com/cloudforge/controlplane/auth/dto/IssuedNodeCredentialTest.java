
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IssuedNodeCredentialTest {

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-29T05:00:00Z");

    private static final String RAW_CREDENTIAL =
            "A".repeat(43);


    private IssuedNodeCredential validCredential() {

        return new IssuedNodeCredential(
                CREDENTIAL_ID,
                NODE_ID,
                RAW_CREDENTIAL,
                CREATED_AT
        );
    }


    @Test
    void shouldCreateValidCredential() {

        IssuedNodeCredential credential =
                validCredential();

        assertEquals(
                CREDENTIAL_ID,
                credential.credentialId()
        );

        assertEquals(
                NODE_ID,
                credential.nodeId()
        );

        assertTrue(
                RAW_CREDENTIAL.equals(
                        credential.rawCredential()
                )
        );

        assertEquals(
                CREATED_AT,
                credential.createdAt()
        );
    }


    @Test
    void shouldRejectNullCredentialId() {

        assertThrows(
                NullPointerException.class,

                () -> new IssuedNodeCredential(
                        null,
                        NODE_ID,
                        RAW_CREDENTIAL,
                        CREATED_AT
                )
        );
    }


    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,

                () -> new IssuedNodeCredential(
                        CREDENTIAL_ID,
                        null,
                        RAW_CREDENTIAL,
                        CREATED_AT
                )
        );
    }


    @Test
    void shouldRejectNullRawCredential() {

        assertThrows(
                NullPointerException.class,

                () -> new IssuedNodeCredential(
                        CREDENTIAL_ID,
                        NODE_ID,
                        null,
                        CREATED_AT
                )
        );
    }


    @Test
    void shouldRejectNullCreatedAt() {

        assertThrows(
                NullPointerException.class,

                () -> new IssuedNodeCredential(
                        CREDENTIAL_ID,
                        NODE_ID,
                        RAW_CREDENTIAL,
                        null
                )
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "invalid-credential",
            "credential with spaces",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"
    })
    void shouldRejectInvalidCredentialFormat(
            String invalidCredential
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> new IssuedNodeCredential(
                                CREDENTIAL_ID,
                                NODE_ID,
                                invalidCredential,
                                CREATED_AT
                        )
                );

        assertEquals(
                "Invalid credential format",
                exception.getMessage()
        );
    }


    @Test
    void shouldRedactCredentialFromToString() {

        IssuedNodeCredential credential =
                validCredential();

        String representation =
                credential.toString();

        assertFalse(
                representation.contains(
                        RAW_CREDENTIAL
                ),
                "Raw credential must not appear in toString"
        );

        assertTrue(
                representation.contains("[REDACTED]")
        );

        assertTrue(
                representation.contains(
                        CREDENTIAL_ID.toString()
                )
        );

        assertTrue(
                representation.contains(
                        NODE_ID.toString()
                )
        );

        assertTrue(
                representation.contains(
                        CREATED_AT.toString()
                )
        );
    }


    @Test
    void shouldAcceptGeneratedCredential() {

        SecretGenerator generator =
                new SecretGenerator();

        SecretHasher hasher =
                new SecretHasher();

        String rawCredential =
                generator.generateSecret();

        IssuedNodeCredential credential =
                new IssuedNodeCredential(
                        CREDENTIAL_ID,
                        NODE_ID,
                        rawCredential,
                        CREATED_AT
                );

        assertTrue(
                hasher.isValidSecretFormat(
                        credential.rawCredential()
                )
        );

        assertFalse(
                credential.toString()
                        .contains(rawCredential)
        );
    }


    @Test
    void shouldSupportRecordValueEquality() {

        IssuedNodeCredential first =
                validCredential();

        IssuedNodeCredential second =
                validCredential();

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }


    @Test
    void shouldDifferentiateDistinctCredentials() {

        IssuedNodeCredential first =
                validCredential();

        IssuedNodeCredential second =
                new IssuedNodeCredential(
                        UUID.randomUUID(),
                        NODE_ID,
                        RAW_CREDENTIAL,
                        CREATED_AT
                );

        assertNotEquals(first, second);
    }
}
