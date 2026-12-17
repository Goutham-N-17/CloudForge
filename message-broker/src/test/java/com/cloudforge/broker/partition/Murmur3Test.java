package com.cloudforge.broker.partition;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The expected values come from the reference implementation of
 * MurmurHash3, x86 32-bit, through the mmh3 library, and include the
 * published test vectors of the algorithm.
 */
class Murmur3Test {

    @ParameterizedTest
    @CsvSource({
            "'', 0",
            "61, 1009084850",
            "6162, -1681926305",
            "616263, -1277324294",
            "61626364, 1139631978",
            "6162636465, -392455434",
            "74657374, -1167338989",
            "48656c6c6f2c20776f726c6421, -1070186941",
            "fffe0080, -1762844945",
            "696e766f6963652dc3a9e282ac, 1167529321",
            "6f726465722d3432, 1259446670",
            "637573746f6d65722d37, 1913901718"
    })
    void shouldMatchTheReferenceImplementation(String hex, int expected) {
        assertEquals(expected, Murmur3.hash32(HexFormat.of().parseHex(hex), 0));
    }

    @Test
    void shouldMatchThePublishedVectors() {

        assertEquals(0, Murmur3.hash32(new byte[0], 0));
        assertEquals(0x514E28B7, Murmur3.hash32(new byte[0], 1));
        assertEquals(0x81F16F39, Murmur3.hash32(new byte[0], 0xffffffff));
        assertEquals(0xba6bd213, Murmur3.hash32(ascii("test"), 0));
        assertEquals(0x704b81dc, Murmur3.hash32(ascii("test"), 0x9747b28c));
        assertEquals(0xc0363e43, Murmur3.hash32(ascii("Hello, world!"), 0));
        assertEquals(0x24884CBA, Murmur3.hash32(ascii("Hello, world!"), 0x9747b28c));
        assertEquals(0x2e4ff723, Murmur3.hash32(ascii("The quick brown fox jumps over the lazy dog"), 0));
        assertEquals(0x2FA826CD, Murmur3.hash32(ascii("The quick brown fox jumps over the lazy dog"), 0x9747b28c));
    }

    @Test
    void shouldHashEveryByteValue() {

        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) i;
        }

        assertEquals(-469103018, Murmur3.hash32(all, 0));
    }

    @Test
    void shouldDependOnTheBytesOnly() {

        byte[] key = ascii("order-42");

        assertEquals(Murmur3.hash32(key, 0), Murmur3.hash32(key.clone(), 0));
        assertEquals(1259446670, Murmur3.hash32(key, 0));
    }

    @Test
    void shouldRequireData() {
        assertThrows(NullPointerException.class, () -> Murmur3.hash32(null, 0));
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
