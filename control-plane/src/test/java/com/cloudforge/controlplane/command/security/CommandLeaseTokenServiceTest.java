package com.cloudforge.controlplane.command.security;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandLeaseTokenServiceTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final String VALID_TOKEN =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private final SecretGenerator secretGenerator =
            new SecretGenerator();

    private final SecretHasher secretHasher =
            new SecretHasher();

    private final CommandLeaseTokenService service =
            new CommandLeaseTokenService(
                    secretGenerator,
                    secretHasher
            );

    // ========================================================
    // B. Shared security constant compatibility
    // ========================================================

    @Test
    void shouldMaintainCompatibleTokenByteLength() {

        assertEquals(
                CommandLimits.LEASE_TOKEN_BYTES,
                SecretGenerator.SECRET_BYTES
        );
    }

    @Test
    void shouldMaintainCompatibleHashLength() {

        assertEquals(
                CommandLimits.LEASE_TOKEN_HASH_LENGTH,
                SecretHasher.HASH_LENGTH
        );
    }

    @Test
    void shouldMaintainCanonicalEncodedTokenLength() {

        int expectedLength =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                new byte[
                                        CommandLimits.LEASE_TOKEN_BYTES
                                ]
                        )
                        .length();

        assertEquals(
                expectedLength,
                SecretGenerator.SECRET_LENGTH
        );
    }

    // ========================================================
    // C. Dependency validation
    // ========================================================

    @Test
    void shouldRejectMissingSecretGenerator() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandLeaseTokenService(
                        null,
                        secretHasher
                )
        );
    }

    @Test
    void shouldRejectMissingSecretHasher() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandLeaseTokenService(
                        secretGenerator,
                        null
                )
        );
    }

    // ========================================================
    // D. Secure token generation
    // ========================================================

    @Test
    void shouldGenerateCanonicalLeaseToken() {

        CommandLeaseToken token = service.generate();

        assertNotNull(token);

        assertEquals(
                43,
                token.rawToken().length()
        );

        assertTrue(
                service.isValidTokenFormat(
                        token.rawToken()
                )
        );

        assertEquals(
                32,
                Base64.getUrlDecoder()
                        .decode(token.rawToken())
                        .length
        );
    }

    @Test
    void shouldGenerateValidHash() {

        CommandLeaseToken token = service.generate();

        assertEquals(
                64,
                token.tokenHash().length()
        );

        assertTrue(
                service.isValidHashFormat(
                        token.tokenHash()
                )
        );
    }

    @Test
    void shouldGenerateCorrespondingTokenAndHash() {

        CommandLeaseToken token = service.generate();

        assertEquals(
                secretHasher.hash(token.rawToken()),
                token.tokenHash()
        );
    }

    @Test
    void shouldGenerateTokensWithoutObservedCollisions() {

        Set<String> rawTokens = new HashSet<>();

        Set<String> tokenHashes = new HashSet<>();

        for (int index = 0; index < 256; index++) {

            CommandLeaseToken token = service.generate();

            assertTrue(
                    rawTokens.add(token.rawToken())
            );

            assertTrue(
                    tokenHashes.add(token.tokenHash())
            );
        }

        assertEquals(256, rawTokens.size());

        assertEquals(256, tokenHashes.size());
    }

    @Test
    void shouldReturnIndependentTokenObjects() {

        CommandLeaseToken first = service.generate();

        CommandLeaseToken second = service.generate();

        assertNotSame(first, second);
    }

    // ========================================================
    // E. Raw token format validation
    // ========================================================

    @Test
    void shouldAcceptCanonicalTokenFormat() {

        assertTrue(
                service.isValidTokenFormat(VALID_TOKEN)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid",
            "+++++++++++++++++++++++++++++++++++++++++++",
            "///////////////////////////////////////////"
    })
    void shouldRejectMalformedTokenFormat(
            String rawToken
    ) {

        assertFalse(
                service.isValidTokenFormat(rawToken)
        );
    }

    @Test
    void shouldRejectPaddedTokenFormat() {

        assertFalse(
                service.isValidTokenFormat(
                        VALID_TOKEN + "="
                )
        );
    }

    @Test
    void shouldRejectShortTokenFormat() {

        assertFalse(
                service.isValidTokenFormat(
                        VALID_TOKEN.substring(1)
                )
        );
    }

    @Test
    void shouldRejectLongTokenFormat() {

        assertFalse(
                service.isValidTokenFormat(
                        VALID_TOKEN + "A"
                )
        );
    }

    @Test
    void shouldRejectNonCanonicalTokenFormat() {

        String nonCanonical =
                VALID_TOKEN.substring(0, 42) + "B";

        assertFalse(
                service.isValidTokenFormat(nonCanonical)
        );
    }

    @Test
    void shouldRejectTokenWithLeadingWhitespace() {

        assertFalse(
                service.isValidTokenFormat(
                        " " + VALID_TOKEN
                )
        );
    }

    @Test
    void shouldRejectTokenWithTrailingWhitespace() {

        assertFalse(
                service.isValidTokenFormat(
                        VALID_TOKEN + "\n"
                )
        );
    }

    // ========================================================
    // F. Persisted hash format validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "1",
            "a",
            "f"
    })
    void shouldAcceptValidLowercaseHash(
            String character
    ) {

        assertTrue(
                service.isValidHashFormat(
                        character.repeat(64)
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid"
    })
    void shouldRejectMalformedHash(
            String tokenHash
    ) {

        assertFalse(
                service.isValidHashFormat(tokenHash)
        );
    }

    @Test
    void shouldRejectUppercaseHash() {

        assertFalse(
                service.isValidHashFormat(
                        "A".repeat(64)
                )
        );
    }

    @Test
    void shouldRejectNonHexadecimalHash() {

        assertFalse(
                service.isValidHashFormat(
                        "g".repeat(64)
                )
        );
    }

    @Test
    void shouldRejectShortHash() {

        assertFalse(
                service.isValidHashFormat(
                        "a".repeat(63)
                )
        );
    }

    @Test
    void shouldRejectLongHash() {

        assertFalse(
                service.isValidHashFormat(
                        "a".repeat(65)
                )
        );
    }

    @Test
    void shouldRejectHashWithWhitespace() {

        assertFalse(
                service.isValidHashFormat(
                        "a".repeat(63) + " "
                )
        );
    }

    // ========================================================
    // G. Token verification
    // ========================================================

    @Test
    void shouldMatchValidTokenAndHash() {

        assertTrue(
                service.matches(
                        VALID_TOKEN,
                        secretHasher.hash(VALID_TOKEN)
                )
        );
    }

    @Test
    void shouldMatchGeneratedToken() {

        CommandLeaseToken token = service.generate();

        assertTrue(
                service.matches(
                        token.rawToken(),
                        token.tokenHash()
                )
        );
    }

    @Test
    void shouldRejectDifferentToken() {

        byte[] differentBytes = new byte[32];

        differentBytes[0] = 1;

        String differentToken =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(differentBytes);

        assertFalse(
                service.matches(
                        differentToken,
                        secretHasher.hash(VALID_TOKEN)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            15,
            31,
            47,
            63
    })
    void shouldRejectModifiedHashAtAnyPosition(
            int position
    ) {

        String validHash =
                secretHasher.hash(VALID_TOKEN);

        char replacement =
                validHash.charAt(position) == '0'
                        ? '1'
                        : '0';

        String modifiedHash =
                validHash.substring(0, position)

                        + replacement

                        + validHash.substring(position + 1);

        assertTrue(
                service.isValidHashFormat(modifiedHash)
        );

        assertFalse(
                service.matches(
                        VALID_TOKEN,
                        modifiedHash
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-token"
    })
    void shouldRejectInvalidSubmittedToken(
            String rawToken
    ) {

        assertFalse(
                service.matches(
                        rawToken,
                        secretHasher.hash(VALID_TOKEN)
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-hash"
    })
    void shouldRejectInvalidExpectedHash(
            String tokenHash
    ) {

        assertFalse(
                service.matches(
                        VALID_TOKEN,
                        tokenHash
                )
        );
    }

    @Test
    void shouldRejectUppercaseExpectedHash() {

        String uppercaseHash =
                secretHasher.hash(VALID_TOKEN)
                        .toUpperCase(Locale.ROOT);

        assertFalse(
                service.matches(
                        VALID_TOKEN,
                        uppercaseHash
                )
        );
    }

    @Test
    void shouldRejectNonCanonicalEquivalentToken() {

        String nonCanonical =
                VALID_TOKEN.substring(0, 42) + "B";

        assertFalse(
                service.matches(
                        nonCanonical,
                        secretHasher.hash(VALID_TOKEN)
                )
        );
    }

    @Test
    void shouldRejectPersistedHashPresentedAsToken() {

        String hash = secretHasher.hash(VALID_TOKEN);

        assertFalse(
                service.matches(hash, hash)
        );
    }

    // ========================================================
    // H. Controlled infrastructure failures
    // ========================================================

    @Test
    void shouldPropagateGeneratorFailure() {

        SecretGenerator mockedGenerator =
                mock(SecretGenerator.class);

        IllegalStateException failure =
                new IllegalStateException(
                        "Random generation unavailable"
                );

        when(
                mockedGenerator.generateSecret()
        ).thenThrow(failure);

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        mockedGenerator,
                        secretHasher
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        testService::generate
                )
        );
    }

    @Test
    void shouldRejectInvalidGeneratedToken() {

        SecretGenerator mockedGenerator =
                mock(SecretGenerator.class);

        when(
                mockedGenerator.generateSecret()
        ).thenReturn("invalid-generated-token");

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        mockedGenerator,
                        secretHasher
                );

        assertThrows(
                IllegalArgumentException.class,
                testService::generate
        );
    }

    @Test
    void shouldPropagateVerificationHashingFailure() {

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

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        secretGenerator,
                        mockedHasher
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> testService.matches(
                                VALID_TOKEN,
                                "a".repeat(64)
                        )
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "invalid",
            "ABC"
    })
    void shouldRejectInvalidCalculatedDigest(
            String calculatedHash
    ) {

        SecretHasher mockedHasher =
                mock(SecretHasher.class);

        when(
                mockedHasher.isValidSecretFormat(VALID_TOKEN)
        ).thenReturn(true);

        when(
                mockedHasher.hash(VALID_TOKEN)
        ).thenReturn(calculatedHash);

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        secretGenerator,
                        mockedHasher
                );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> testService.matches(
                                VALID_TOKEN,
                                "a".repeat(64)
                        )
                );

        assertEquals(
                "Invalid calculated execution lease token hash",
                exception.getMessage()
        );
    }

    @Test
    void shouldAvoidHashingMalformedToken() {

        SecretHasher mockedHasher =
                mock(SecretHasher.class);

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        secretGenerator,
                        mockedHasher
                );

        when(
                mockedHasher.isValidSecretFormat("invalid")
        ).thenReturn(false);

        assertFalse(
                testService.matches(
                        "invalid",
                        "a".repeat(64)
                )
        );

        verify(
                mockedHasher,
                never()
        ).hash(anyString());
    }

    @Test
    void shouldRejectMalformedHashBeforeTokenValidation() {

        SecretHasher mockedHasher =
                mock(SecretHasher.class);

        CommandLeaseTokenService testService =
                new CommandLeaseTokenService(
                        secretGenerator,
                        mockedHasher
                );

        assertFalse(
                testService.matches(
                        VALID_TOKEN,
                        "invalid-hash"
                )
        );

        verifyNoInteractions(mockedHasher);
    }
}