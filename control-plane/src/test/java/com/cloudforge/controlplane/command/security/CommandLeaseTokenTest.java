package com.cloudforge.controlplane.command.security;

import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandLeaseTokenTest {

    private static final String VALID_TOKEN =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private final SecretHasher secretHasher =
            new SecretHasher();

    // ========================================================
    // A. Valid token construction
    // ========================================================

    @Test
    void shouldConstructValidLeaseToken() {

        CommandLeaseToken token =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        assertEquals(
                VALID_TOKEN,
                token.rawToken()
        );

        assertEquals(
                secretHasher.hash(VALID_TOKEN),
                token.tokenHash()
        );
    }

    @Test
    void shouldDeriveHashFromEncodedToken()
            throws Exception {

        CommandLeaseToken token =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        byte[] expectedDigest =
                MessageDigest.getInstance("SHA-256")
                        .digest(
                                VALID_TOKEN.getBytes(
                                        StandardCharsets.UTF_8
                                )
                        );

        assertEquals(
                HexFormat.of().formatHex(expectedDigest),
                token.tokenHash()
        );
    }

    @Test
    void shouldProduceLowercaseHexadecimalHash() {

        CommandLeaseToken token =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        assertEquals(64, token.tokenHash().length());

        assertTrue(
                token.tokenHash().matches("[a-f0-9]{64}")
        );
    }

    // ========================================================
    // B. Invalid token construction
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-token",
            "+++++++++++++++++++++++++++++++++++++++++++",
            "///////////////////////////////////////////"
    })
    void shouldRejectMalformedRawToken(
            String rawToken
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandLeaseToken(
                                rawToken,
                                secretHasher
                        )
                );

        assertEquals(
                "Invalid execution lease token format",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectPaddedToken() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandLeaseToken(
                        VALID_TOKEN + "=",
                        secretHasher
                )
        );
    }

    @Test
    void shouldRejectNonCanonicalToken() {

        String nonCanonical =
                VALID_TOKEN.substring(0, 42) + "B";

        assertArrayEquals(
                Base64.getUrlDecoder().decode(VALID_TOKEN),
                Base64.getUrlDecoder().decode(nonCanonical)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandLeaseToken(
                        nonCanonical,
                        secretHasher
                )
        );
    }

    @Test
    void shouldRejectShortToken() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandLeaseToken(
                        VALID_TOKEN.substring(1),
                        secretHasher
                )
        );
    }

    @Test
    void shouldRejectLongToken() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandLeaseToken(
                        VALID_TOKEN + "A",
                        secretHasher
                )
        );
    }

    @Test
    void shouldRejectMissingHasher() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandLeaseToken(
                        VALID_TOKEN,
                        null
                )
        );
    }

    // ========================================================
    // C. Infrastructure failure handling
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "invalid",
            "A"
    })
    void shouldRejectMalformedCalculatedHash(
            String invalidHash
    ) {

        SecretHasher mockedHasher =
                mock(SecretHasher.class);

        when(
                mockedHasher.isValidSecretFormat(VALID_TOKEN)
        ).thenReturn(true);

        when(
                mockedHasher.hash(VALID_TOKEN)
        ).thenReturn(invalidHash);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> new CommandLeaseToken(
                                VALID_TOKEN,
                                mockedHasher
                        )
                );

        assertEquals(
                "Invalid generated execution lease token hash",
                exception.getMessage()
        );
    }

    @Test
    void shouldPropagateHashingFailure() {

        SecretHasher mockedHasher =
                mock(SecretHasher.class);

        IllegalStateException failure =
                new IllegalStateException(
                        "Hashing unavailable"
                );

        when(
                mockedHasher.isValidSecretFormat(VALID_TOKEN)
        ).thenReturn(true);

        when(
                mockedHasher.hash(VALID_TOKEN)
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> new CommandLeaseToken(
                                VALID_TOKEN,
                                mockedHasher
                        )
                )
        );
    }

    // ========================================================
    // D. Sensitive data protection
    // ========================================================

    @Test
    void shouldRedactRawToken() {

        CommandLeaseToken token =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        assertFalse(
                token.toString().contains(token.rawToken())
        );

        assertTrue(
                token.toString().contains(
                        "rawToken=[REDACTED]"
                )
        );
    }

    @Test
    void shouldRedactTokenHash() {

        CommandLeaseToken token =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        assertFalse(
                token.toString().contains(token.tokenHash())
        );

        assertTrue(
                token.toString().contains(
                        "tokenHash=[REDACTED]"
                )
        );
    }

    @Test
    void shouldNotExposeInvalidTokenInException() {

        String invalidToken =
                "private-test-secret";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandLeaseToken(
                                invalidToken,
                                secretHasher
                        )
                );

        assertFalse(
                exception.toString().contains(invalidToken)
        );
    }

    // ========================================================
    // E. Structural guarantees
    // ========================================================

    @Test
    void shouldBeFinalClass() {

        assertTrue(
                Modifier.isFinal(
                        CommandLeaseToken.class.getModifiers()
                )
        );
    }

    @Test
    void shouldRestrictConstructorVisibility()
            throws Exception {

        int modifiers =
                CommandLeaseToken.class
                        .getDeclaredConstructor(
                                String.class,
                                SecretHasher.class
                        )
                        .getModifiers();

        assertFalse(Modifier.isPublic(modifiers));

        assertFalse(Modifier.isProtected(modifiers));

        assertFalse(Modifier.isPrivate(modifiers));
    }

    @Test
    void shouldKeepSensitiveFieldsPrivateAndFinal()
            throws Exception {

        for (String fieldName :
                new String[]{"rawToken", "tokenHash"}) {

            int modifiers =
                    CommandLeaseToken.class
                            .getDeclaredField(fieldName)
                            .getModifiers();

            assertTrue(Modifier.isPrivate(modifiers));

            assertTrue(Modifier.isFinal(modifiers));
        }
    }

    @Test
    void shouldUseIdentityBasedEquality() {

        CommandLeaseToken first =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        CommandLeaseToken second =
                new CommandLeaseToken(
                        VALID_TOKEN,
                        secretHasher
                );

        assertNotEquals(first, second);

        assertEquals(first, first);
    }
}