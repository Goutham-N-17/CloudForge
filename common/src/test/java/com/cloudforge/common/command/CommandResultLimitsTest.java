package com.cloudforge.common.command;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the shared execution result and HTTP
 * transport size contracts.
 *
 * These tests validate byte-count boundaries only.
 * JSON structure and serialization correctness
 * belong to subsequent validation layers.
 */
class CommandResultLimitsTest {

    // ========================================================
    // A. Shared constant verification
    // ========================================================

    @Test
    void shouldDefineExpectedResultSizeLimit() {

        assertEquals(
                16_384,
                CommandLimits.MAX_RESULT_BYTES
        );
    }

    @Test
    void shouldDefineExpectedRequestSizeLimit() {

        assertEquals(
                32_768,
                CommandLimits.MAX_RESULT_REQUEST_BYTES
        );
    }

    @Test
    void shouldDefineExpectedResponseSizeLimit() {

        assertEquals(
                16_384,
                CommandLimits.MAX_RESULT_RESPONSE_BYTES
        );
    }

    @Test
    void shouldPreserveExistingPayloadSizeLimit() {

        assertEquals(
                16_384,
                CommandLimits.MAX_PAYLOAD_BYTES
        );
    }

    @Test
    void shouldAllowRequestOverheadBeyondResultLimit() {

        assertTrue(
                CommandLimits.MAX_RESULT_REQUEST_BYTES
                        > CommandLimits.MAX_RESULT_BYTES
        );
    }

    @Test
    void shouldPreserveExpectedRequestOverheadCapacity() {

        assertEquals(
                16_384,
                CommandLimits.MAX_RESULT_REQUEST_BYTES
                        - CommandLimits.MAX_RESULT_BYTES
        );
    }

    // ========================================================
    // B. Valid serialized result sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            3,
            100,
            1024,
            4096,
            8192,
            16383,
            16384
    })
    void shouldAcceptValidResultSizes(int sizeBytes) {

        assertTrue(
                CommandLimits.isValidResultSize(sizeBytes)
        );
    }

    // ========================================================
    // C. Invalid serialized result sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -32768,
            -16384,
            -1024,
            -2,
            -1,
            0,
            16385,
            32768,
            65536,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidResultSizes(int sizeBytes) {

        assertFalse(
                CommandLimits.isValidResultSize(sizeBytes)
        );
    }

    // ========================================================
    // D. Valid result submission request sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            100,
            1024,
            8192,
            16384,
            16385,
            24576,
            32767,
            32768
    })
    void shouldAcceptValidRequestSizes(int sizeBytes) {

        assertTrue(
                CommandLimits.isValidResultRequestSize(
                        sizeBytes
                )
        );
    }

    // ========================================================
    // E. Invalid result submission request sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -32768,
            -16384,
            -1024,
            -2,
            -1,
            0,
            32769,
            65536,
            1048576,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidRequestSizes(int sizeBytes) {

        assertFalse(
                CommandLimits.isValidResultRequestSize(
                        sizeBytes
                )
        );
    }

    // ========================================================
    // F. Valid result acknowledgement response sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            3,
            100,
            1024,
            4096,
            8192,
            16383,
            16384
    })
    void shouldAcceptValidResponseSizes(int sizeBytes) {

        assertTrue(
                CommandLimits.isValidResultResponseSize(
                        sizeBytes
                )
        );
    }

    // ========================================================
    // G. Invalid result acknowledgement response sizes
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -32768,
            -16384,
            -1024,
            -2,
            -1,
            0,
            16385,
            32768,
            65536,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidResponseSizes(int sizeBytes) {

        assertFalse(
                CommandLimits.isValidResultResponseSize(
                        sizeBytes
                )
        );
    }

    // ========================================================
    // H. Cross-contract consistency
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            1024,
            8192,
            16383,
            16384
    })
    void shouldAcceptSharedValidSizes(int sizeBytes) {

        assertAll(
                () -> assertTrue(
                        CommandLimits.isValidResultSize(
                                sizeBytes
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                sizeBytes
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultResponseSize(
                                sizeBytes
                        )
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            16386,
            20000,
            24576,
            32767,
            32768
    })
    void shouldDistinguishRequestAndResultLimits(
            int sizeBytes
    ) {

        assertAll(
                () -> assertFalse(
                        CommandLimits.isValidResultSize(
                                sizeBytes
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                sizeBytes
                        )
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultResponseSize(
                                sizeBytes
                        )
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            32769,
            65536,
            Integer.MAX_VALUE
    })
    void shouldRejectSizesInvalidAcrossAllContracts(
            int sizeBytes
    ) {

        assertAll(
                () -> assertFalse(
                        CommandLimits.isValidResultSize(
                                sizeBytes
                        )
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultRequestSize(
                                sizeBytes
                        )
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultResponseSize(
                                sizeBytes
                        )
                )
        );
    }

    // ========================================================
    // I. Existing payload contract regression
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            2,
            1024,
            8192,
            16383,
            16384,
            16385,
            32768,
            Integer.MAX_VALUE
    })
    void shouldPreservePayloadBoundaryBehavior(
            int sizeBytes
    ) {

        boolean expected =
                sizeBytes > 0 && sizeBytes <= 16_384;

        assertEquals(
                expected,
                CommandLimits.isValidPayloadSize(sizeBytes)
        );
    }

    // ========================================================
    // J. Exact boundary verification
    // ========================================================

    @Test
    void shouldEnforceExactResultBoundary() {

        int maximum = CommandLimits.MAX_RESULT_BYTES;

        assertAll(
                () -> assertTrue(
                        CommandLimits.isValidResultSize(
                                maximum - 1
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultSize(maximum)
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultSize(
                                maximum + 1
                        )
                )
        );
    }

    @Test
    void shouldEnforceExactRequestBoundary() {

        int maximum =
                CommandLimits.MAX_RESULT_REQUEST_BYTES;

        assertAll(
                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                maximum - 1
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                maximum
                        )
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultRequestSize(
                                maximum + 1
                        )
                )
        );
    }

    @Test
    void shouldEnforceExactResponseBoundary() {

        int maximum =
                CommandLimits.MAX_RESULT_RESPONSE_BYTES;

        assertAll(
                () -> assertTrue(
                        CommandLimits.isValidResultResponseSize(
                                maximum - 1
                        )
                ),
                () -> assertTrue(
                        CommandLimits.isValidResultResponseSize(
                                maximum
                        )
                ),
                () -> assertFalse(
                        CommandLimits.isValidResultResponseSize(
                                maximum + 1
                        )
                )
        );
    }
}