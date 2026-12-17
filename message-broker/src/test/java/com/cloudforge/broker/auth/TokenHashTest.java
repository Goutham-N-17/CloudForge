package com.cloudforge.broker.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenHashTest {

    /** SHA-256 of the ASCII text "abc", from FIPS 180-2. */
    private static final String ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void shouldHashTheUtf8BytesOfTheToken() {

        assertEquals(ABC, TokenHash.of("abc").hex());
    }

    @Test
    void shouldParseHexInEitherCase() {

        assertEquals(ABC, TokenHash.parse(ABC).hex());
        assertEquals(ABC, TokenHash.parse(ABC.toUpperCase()).hex());
        assertEquals(TokenHash.parse(ABC), TokenHash.parse(ABC.toUpperCase()));
        assertEquals(TokenHash.parse(ABC).hashCode(), TokenHash.parse(ABC.toUpperCase()).hashCode());
    }

    @Test
    void shouldMatchOnlyTheSameHash() {

        assertTrue(TokenHash.parse(ABC).matches(TokenHash.of("abc")));
        assertFalse(TokenHash.parse(ABC).matches(TokenHash.of("abd")));
        assertNotEquals(TokenHash.of("abc"), TokenHash.of("abd"));
        assertNotEquals(TokenHash.of("abc"), ABC);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "ba7816bf",
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015a",
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad0",
            "za7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            " ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015a"
    })
    void shouldRejectMalformedHashesWithoutRepeatingThem(String value) {

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> TokenHash.parse(value));

        assertEquals("A token hash must have 64 hexadecimal characters", error.getMessage());
    }

    @Test
    void shouldRejectNull() {

        assertThrows(IllegalArgumentException.class, () -> TokenHash.parse(null));
        assertThrows(NullPointerException.class, () -> TokenHash.of(null));
    }

    @Test
    void shouldNeverPrintTheHash() {

        assertFalse(TokenHash.parse(ABC).toString().contains("ba7816bf"));
        assertEquals("TokenHash[<set>]", TokenHash.parse(ABC).toString());
    }
}
