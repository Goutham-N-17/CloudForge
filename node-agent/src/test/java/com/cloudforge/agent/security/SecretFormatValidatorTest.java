package com.cloudforge.agent.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SecretFormatValidatorTest {

    private static final String BASE64URL_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                    + "abcdefghijklmnopqrstuvwxyz"
                    + "0123456789-_";

    private static final String CANONICAL_FINAL_CHARACTERS =
            "AEIMQUYcgkosw048";

    private static final String VALID_SECRET =
            "A".repeat(43);

    private static final Base64.Encoder ENCODER =
            Base64.getUrlEncoder().withoutPadding();

    private static final Base64.Decoder DECODER =
            Base64.getUrlDecoder();

    // ==========================================
    // Secret format constants
    // ==========================================

    @Test
    void shouldExposeCorrectSecretConstants() {

        assertEquals(
                32,
                SecretFormatValidator.SECRET_BYTES
        );

        assertEquals(
                43,
                SecretFormatValidator.SECRET_LENGTH
        );
    }

    // ==========================================
    // Valid canonical secrets
    // ==========================================

    @Test
    void shouldAcceptCanonicalSecret() {

        assertTrue(
                SecretFormatValidator.isValid(
                        VALID_SECRET
                )
        );
    }

    @Test
    void shouldAcceptAllCanonicalFinalCharacters() {

        for (char character :
                CANONICAL_FINAL_CHARACTERS.toCharArray()) {

            String secret =
                    "A".repeat(42) + character;

            assertTrue(
                    SecretFormatValidator.isValid(secret)
            );
        }
    }

    @Test
    void shouldAcceptAllBase64UrlCharactersInPrefix() {

        for (char character :
                BASE64URL_ALPHABET.toCharArray()) {

            String secret =
                    character + "A".repeat(42);

            assertTrue(
                    SecretFormatValidator.isValid(secret)
            );
        }
    }

    @Test
    void shouldAcceptCanonicalEncodedByteArrays() {

        Random random = new Random(42);

        for (int index = 0; index < 1000; index++) {

            byte[] bytes = new byte[32];

            random.nextBytes(bytes);

            String secret =
                    ENCODER.encodeToString(bytes);

            assertTrue(
                    SecretFormatValidator.isValid(secret)
            );
        }
    }

    // ==========================================
    // Noncanonical representations
    // ==========================================

    @Test
    void shouldRejectAllNoncanonicalFinalCharacters() {

        for (char character :
                BASE64URL_ALPHABET.toCharArray()) {

            if (CANONICAL_FINAL_CHARACTERS
                    .indexOf(character) >= 0) {

                continue;
            }

            String secret =
                    "A".repeat(42) + character;

            assertFalse(
                    SecretFormatValidator.isValid(secret)
            );
        }
    }

    @Test
    void shouldRejectNoncanonicalEncodingOfSameBytes() {

        String canonicalSecret =
                "A".repeat(43);

        String noncanonicalSecret =
                "A".repeat(42) + "B";

        assertArrayEquals(
                DECODER.decode(canonicalSecret),
                DECODER.decode(noncanonicalSecret)
        );

        assertTrue(
                SecretFormatValidator.isValid(
                        canonicalSecret
                )
        );

        assertFalse(
                SecretFormatValidator.isValid(
                        noncanonicalSecret
                )
        );
    }

    @Test
    void shouldAgreeWithCanonicalBase64UrlRoundTrip() {

        Random random = new Random(43);

        for (int index = 0; index < 2000; index++) {

            StringBuilder candidate =
                    new StringBuilder(43);

            for (int position = 0;
                    position < 43;
                    position++) {

                int alphabetIndex =
                        random.nextInt(
                                BASE64URL_ALPHABET.length()
                        );

                candidate.append(
                        BASE64URL_ALPHABET.charAt(
                                alphabetIndex
                        )
                );
            }

            String secret = candidate.toString();

            byte[] decoded = DECODER.decode(secret);

            boolean expected =
                    decoded.length == 32

                            && ENCODER.encodeToString(decoded)
                                      .equals(secret);

            assertEquals(
                    expected,
                    SecretFormatValidator.isValid(secret)
            );
        }
    }

    // ==========================================
    // Null and empty inputs
    // ==========================================

    @Test
    void shouldRejectNullSecret() {

        assertFalse(
                SecretFormatValidator.isValid(null)
        );
    }

    @Test
    void shouldRejectEmptySecret() {

        assertFalse(
                SecretFormatValidator.isValid("")
        );
    }

    // ==========================================
    // Secret length validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            31,
            32,
            41,
            42,
            44,
            45,
            64,
            128,
            1024
    })
    void shouldRejectInvalidSecretLengths(
            int length
    ) {

        String secret = "A".repeat(length);

        assertFalse(
                SecretFormatValidator.isValid(secret)
        );
    }

    // ==========================================
    // Invalid alphabet characters
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "+",
            "/",
            "=",
            " ",
            "\t",
            "\n",
            "\r",
            "\u0000",
            ".",
            "*",
            ":",
            "@",
            "\u00E9",
            "\u4E2D"
    })
    void shouldRejectInvalidPrefixCharacters(
            String character
    ) {

        String secret =
                character + "A".repeat(42);

        assertFalse(
                SecretFormatValidator.isValid(secret)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "+",
            "/",
            "=",
            " ",
            "\t",
            "\n",
            "\u0000",
            "\u00E9"
    })
    void shouldRejectInvalidFinalCharacters(
            String character
    ) {

        String secret =
                "A".repeat(42) + character;

        assertFalse(
                SecretFormatValidator.isValid(secret)
        );
    }

    // ==========================================
    // Whitespace and padding
    // ==========================================

    @Test
    void shouldRejectLeadingWhitespace() {

        assertFalse(
                SecretFormatValidator.isValid(
                        " " + VALID_SECRET
                )
        );
    }

    @Test
    void shouldRejectTrailingWhitespace() {

        assertFalse(
                SecretFormatValidator.isValid(
                        VALID_SECRET + " "
                )
        );
    }

    @Test
    void shouldRejectPaddedSecret() {

        assertFalse(
                SecretFormatValidator.isValid(
                        VALID_SECRET + "="
                )
        );
    }

    // ==========================================
    // Strict validation method
    // ==========================================

    @Test
    void shouldNotThrowForValidSecret() {

        assertDoesNotThrow(
                () -> SecretFormatValidator.requireValid(
                        VALID_SECRET
                )
        );
    }

    @Test
    void shouldThrowForNullSecret() {

        assertThrows(
                IllegalArgumentException.class,

                () -> SecretFormatValidator.requireValid(
                        null
                )
        );
    }

    @Test
    void shouldThrowForMalformedSecret() {

        assertThrows(
                IllegalArgumentException.class,

                () -> SecretFormatValidator.requireValid(
                        "invalid-secret"
                )
        );
    }

    @Test
    void shouldThrowForNoncanonicalSecret() {

        assertThrows(
                IllegalArgumentException.class,

                () -> SecretFormatValidator.requireValid(
                        "A".repeat(42) + "B"
                )
        );
    }

    @Test
    void shouldNeverExposeSecretInExceptionMessage() {

        String fictionalSecret =
                "fictional-sensitive-token-value";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> SecretFormatValidator
                                .requireValid(fictionalSecret)
                );

        assertEquals(
                "Invalid CloudForge secret format",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());
    }
}