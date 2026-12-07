package com.cloudforge.agent.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import java.nio.charset.StandardCharsets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StrictUtf8DecoderTest {

    private static final String INVALID_UTF8_MESSAGE =
            "HTTP response contains invalid UTF-8";

    private static final String UNEXPECTED_BOM_MESSAGE =
            "HTTP response contains an unexpected byte order mark";

    // ==========================================
    // Reusable test helpers
    // ==========================================

    private static byte[] utf8(String value) {

        return value.getBytes(
                StandardCharsets.UTF_8
        );
    }

    private static byte[] hex(String value) {

        return HexFormat.of().parseHex(
                value.replace(" ", "")
        );
    }

    private static byte[] concatenate(
            byte[] first,
            byte[] second
    ) {

        byte[] result = Arrays.copyOf(
                first,
                first.length + second.length
        );

        System.arraycopy(
                second,
                0,
                result,
                first.length,
                second.length
        );

        return result;
    }

    private static IOException assertInvalidUtf8(
            byte[] bytes
    ) {

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> StrictUtf8Decoder.decode(bytes)
                );

        assertEquals(
                INVALID_UTF8_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );

        return exception;
    }

    private static void assertUnexpectedBom(
            byte[] bytes
    ) {

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> StrictUtf8Decoder.decode(bytes)
                );

        assertEquals(
                UNEXPECTED_BOM_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    // ==========================================
    // Valid ASCII and Unicode text
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CloudForge",
            "Node Agent",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
            "abcdefghijklmnopqrstuvwxyz",
            "0123456789",
            "hello-world_123",
            " ",
            "\t\r\n",
            "{\"status\":\"UP\"}",
            "\u00E9",
            "\u20B9",
            "\u4E2D\u6587",
            "\u0915\u094D\u0932\u093E\u0909\u0921",
            "\u0C95\u0CA8\u0CCD\u0CA8\u0CA1",
            "\u0627\u0644\u0639\u0631\u0628\u064A\u0629",
            "\uD83D\uDE00",
            "CloudForge-\u20B9-\uD83D\uDE00",
            "\u0000",
            "\uFFFD"
    })
    void shouldDecodeValidUtf8Text(String expected)
            throws Exception {

        assertEquals(

                expected,

                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    @Test
    void shouldDecodeEmptyByteArray()
            throws Exception {

        assertEquals(
                "",
                StrictUtf8Decoder.decode(
                        new byte[0]
                )
        );
    }

    // ==========================================
    // Unicode code point boundaries
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            0x0000,
            0x0001,
            0x007F,
            0x0080,
            0x07FF,
            0x0800,
            0xD7FF,
            0xE000,
            0xFFFD,
            0xFFFF,
            0x10000,
            0x1F600,
            0x10FFFF
    })
    void shouldDecodeValidUnicodeBoundaries(
            int codePoint
    ) throws Exception {

        String expected =
                new String(
                        Character.toChars(codePoint)
                );

        assertEquals(

                expected,

                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    // ==========================================
    // Independently specified UTF-8 byte sequences
    // ==========================================

    @Test
    void shouldDecodeKnownOneByteSequence()
            throws Exception {

        assertEquals(
                "A",
                StrictUtf8Decoder.decode(
                        hex("41")
                )
        );
    }

    @Test
    void shouldDecodeKnownTwoByteSequence()
            throws Exception {

        assertEquals(
                "\u00E9",
                StrictUtf8Decoder.decode(
                        hex("C3 A9")
                )
        );
    }

    @Test
    void shouldDecodeKnownThreeByteSequence()
            throws Exception {

        assertEquals(
                "\u20B9",
                StrictUtf8Decoder.decode(
                        hex("E2 82 B9")
                )
        );
    }

    @Test
    void shouldDecodeKnownFourByteSequence()
            throws Exception {

        assertEquals(
                "\uD83D\uDE00",
                StrictUtf8Decoder.decode(
                        hex("F0 9F 98 80")
                )
        );
    }

    @Test
    void shouldDecodeMixedWidthUtf8Sequences()
            throws Exception {

        assertEquals(

                "A\u00E9\u20B9\uD83D\uDE00",

                StrictUtf8Decoder.decode(
                        hex(
                                "41 C3 A9 E2 82 B9 F0 9F 98 80"
                        )
                )
        );
    }

    // ==========================================
    // Invalid leading bytes
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "80",
            "81",
            "BF",
            "C0",
            "C1",
            "F5",
            "F6",
            "F7",
            "F8",
            "F9",
            "FA",
            "FB",
            "FC",
            "FD",
            "FE",
            "FF"
    })
    void shouldRejectInvalidLeadingBytes(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Invalid continuation bytes
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "C2 20",
            "C2 7F",
            "C2 C0",
            "C2 FF",
            "C3 28",
            "E2 28 A1",
            "E2 82 41",
            "E2 FF AC",
            "F0 28 8C BC",
            "F0 90 41 80",
            "F0 90 80 41",
            "F0 90 FF 80",
            "F1 80 80 FF"
    })
    void shouldRejectInvalidContinuationBytes(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Truncated multibyte sequences
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "C2",
            "DF",
            "E0",
            "E0 A0",
            "E2",
            "E2 82",
            "EF BB",
            "F0",
            "F0 90",
            "F0 90 80",
            "F4",
            "F4 8F",
            "F4 8F BF"
    })
    void shouldRejectTruncatedUtf8Sequences(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Overlong UTF-8 encodings
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "C0 80",
            "C0 AF",
            "C1 BF",
            "E0 80 80",
            "E0 80 AF",
            "E0 9F BF",
            "F0 80 80 80",
            "F0 80 80 AF",
            "F0 8F BF BF"
    })
    void shouldRejectOverlongUtf8Encodings(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Encoded UTF-16 surrogate code points
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "ED A0 80",
            "ED A0 BF",
            "ED AF BF",
            "ED B0 80",
            "ED B0 BF",
            "ED BF BF",
            "ED A0 80 ED B0 80",
            "ED A0 BD ED B8 80"
    })
    void shouldRejectEncodedSurrogateCodePoints(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Code points outside Unicode range
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "F4 90 80 80",
            "F4 BF BF BF",
            "F5 80 80 80",
            "F7 BF BF BF",
            "F8 88 80 80 80",
            "FC 84 80 80 80 80"
    })
    void shouldRejectCodePointsAboveUnicodeMaximum(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Invalid bytes within otherwise valid text
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "FF 41",
            "41 FF",
            "41 FF 42",
            "41 C3 28 42",
            "41 E2 82",
            "41 F0 90 80",
            "41 C0 AF 42",
            "41 ED A0 80 42"
    })
    void shouldRejectEntireResponseContainingInvalidBytes(
            String sequence
    ) {

        assertInvalidUtf8(
                hex(sequence)
        );
    }

    // ==========================================
    // Byte order mark policy
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "CloudForge",
            "{\"status\":\"UP\"}",
            "\u20B9",
            "\uD83D\uDE00",
            "\uFEFF"
    })
    void shouldRejectLeadingUtf8ByteOrderMark(
            String content
    ) {

        byte[] bytes =
                concatenate(
                        hex("EF BB BF"),
                        utf8(content)
                );

        assertUnexpectedBom(bytes);
    }

    @Test
    void shouldPreserveInternalByteOrderMark()
            throws Exception {

        String expected =
                "Cloud\uFEFFForge";

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    @Test
    void shouldPreserveTrailingByteOrderMark()
            throws Exception {

        String expected =
                "CloudForge\uFEFF";

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    @Test
    void shouldPreserveByteOrderMarkInsideJsonString()
            throws Exception {

        String expected =
                "{\"nodeName\":\"Cloud\uFEFFForge\"}";

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    // ==========================================
    // JSON compatibility
    // ==========================================

    @Test
    void shouldPreserveValidRegistrationJson()
            throws Exception {

        String json =
                "{\"nodeName\":\"CloudForge-\u20B9\","
                        + "\"credential\":\""
                        + "A".repeat(43)
                        + "\"}";

        assertEquals(
                json,
                StrictUtf8Decoder.decode(
                        utf8(json)
                )
        );
    }

    @Test
    void shouldNotPerformJsonSyntaxValidation()
            throws Exception {

        String invalidJson =
                "not-valid-json";

        assertEquals(
                invalidJson,
                StrictUtf8Decoder.decode(
                        utf8(invalidJson)
                )
        );
    }

    @Test
    void shouldPreserveJsonWhitespace()
            throws Exception {

        String json =
                " \r\n\t{\"status\":\"UP\"}\r\n ";

        assertEquals(
                json,
                StrictUtf8Decoder.decode(
                        utf8(json)
                )
        );
    }

    // ==========================================
    // Input integrity
    // ==========================================

    @Test
    void shouldNotModifyValidInputArray()
            throws Exception {

        byte[] bytes =
                utf8("CloudForge-\u20B9");

        byte[] original = bytes.clone();

        StrictUtf8Decoder.decode(bytes);

        assertArrayEquals(
                original,
                bytes
        );
    }

    @Test
    void shouldNotModifyMalformedInputArray() {

        byte[] bytes =
                hex("41 C3 28 42");

        byte[] original = bytes.clone();

        assertInvalidUtf8(bytes);

        assertArrayEquals(
                original,
                bytes
        );
    }

    @Test
    void shouldRejectNullInput() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,

                        () -> StrictUtf8Decoder.decode(null)
                );

        assertEquals(
                "Response bytes are required",
                exception.getMessage()
        );
    }

    // ==========================================
    // Response-sized input
    // ==========================================

    @Test
    void shouldDecodeMaximumSizedAsciiResponse()
            throws Exception {

        String expected =
                "A".repeat(16384);

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    @Test
    void shouldDecodeMaximumSizedMultibyteResponse()
            throws Exception {

        String expected =
                "\uD83D\uDE00".repeat(4096);

        byte[] bytes = utf8(expected);

        assertEquals(
                16384,
                bytes.length
        );

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(bytes)
        );
    }

    @Test
    void shouldLeaveSizeEnforcementToSubscriber()
            throws Exception {

        String expected =
                "A".repeat(16385);

        assertEquals(
                expected,
                StrictUtf8Decoder.decode(
                        utf8(expected)
                )
        );
    }

    // ==========================================
    // Error diagnostic protection
    // ==========================================

    @Test
    void shouldNotExposeSensitiveResponseContents() {

        String fictionalSecret =
                "fictional-sensitive-credential";

        byte[] bytes =
                concatenate(
                        utf8(fictionalSecret),
                        hex("FF")
                );

        IOException exception =
                assertInvalidUtf8(bytes);

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeSensitiveBomResponse() {

        String fictionalSecret =
                "fictional-sensitive-registration-data";

        byte[] bytes =
                concatenate(
                        hex("EF BB BF"),
                        utf8(fictionalSecret)
                );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> StrictUtf8Decoder.decode(bytes)
                );

        assertFalse(
                exception.toString()
                        .contains(fictionalSecret)
        );

        assertEquals(
                UNEXPECTED_BOM_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    // ==========================================
    // Independent decoding operations
    // ==========================================

    @Test
    void shouldDecodeValidInputAfterFailure()
            throws Exception {

        assertInvalidUtf8(
                hex("FF")
        );

        assertEquals(

                "CloudForge",

                StrictUtf8Decoder.decode(
                        utf8("CloudForge")
                )
        );
    }

    @Test
    void shouldDecodeRepeatedIndependentResponses()
            throws Exception {

        for (int index = 0; index < 100; index++) {

            String expected =
                    "response-" + index + "-\u20B9";

            assertEquals(
                    expected,
                    StrictUtf8Decoder.decode(
                            utf8(expected)
                    )
            );
        }
    }

    // ==========================================
    // Deterministic randomized Unicode coverage
    // ==========================================

    @Test
    void shouldRoundTripRandomValidUnicodeStrings()
            throws Exception {

        Random random =
                new Random(20261205L);

        for (int sample = 0; sample < 1000; sample++) {

            StringBuilder expected =
                    new StringBuilder();

            int length =
                    1 + random.nextInt(32);

            for (int index = 0;
                 index < length;
                 index++) {

                int codePoint;

                do {

                    codePoint =
                            random.nextInt(
                                    Character.MAX_CODE_POINT + 1
                            );

                } while (

                        (codePoint >= 0xD800
                                && codePoint <= 0xDFFF)

                                || (index == 0
                                    && codePoint == 0xFEFF)
                );

                expected.appendCodePoint(
                        codePoint
                );
            }

            String value =
                    expected.toString();

            assertEquals(

                    value,

                    StrictUtf8Decoder.decode(
                            utf8(value)
                    ),

                    "Unicode sample " + sample
            );
        }
    }

    // ==========================================
    // Concurrent decoding verification
    // ==========================================

    @Test
    void shouldSupportConcurrentIndependentDecoding()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(4);

        try {

            List<Callable<String>> tasks =
                    new ArrayList<>();

            for (int index = 0;
                 index < 100;
                 index++) {

                String expected =
                        "response-" + index
                                + "-\u20B9-\uD83D\uDE00";

                tasks.add(
                        () -> StrictUtf8Decoder.decode(
                                utf8(expected)
                        )
                );
            }

            List<Future<String>> results =
                    executor.invokeAll(
                            tasks,
                            5,
                            TimeUnit.SECONDS
                    );

            for (int index = 0;
                 index < results.size();
                 index++) {

                assertEquals(

                        "response-" + index
                                + "-\u20B9-\uD83D\uDE00",

                        results.get(index)
                                .get(1, TimeUnit.SECONDS)
                );
            }

        } finally {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }
}