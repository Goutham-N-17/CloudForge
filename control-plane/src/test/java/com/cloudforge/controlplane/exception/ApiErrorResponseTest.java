
package com.cloudforge.controlplane.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ApiErrorResponseTest {

    private static final Instant TIMESTAMP =
            Instant.parse("2026-11-30T00:00:00Z");

    private static final String CODE =
            "AUTHENTICATION_FAILED";

    private static final String MESSAGE =
            "Node authentication failed";

    private static final String PATH =
            "/api/v1/agents/example-node/heartbeat";


    private ApiErrorResponse createResponse() {

        return new ApiErrorResponse(
                TIMESTAMP,
                401,
                CODE,
                MESSAGE,
                PATH
        );
    }


    // ==========================================
    // Valid error response
    // ==========================================

    @Test
    void shouldCreateValidErrorResponse() {

        ApiErrorResponse response =
                createResponse();

        assertEquals(
                TIMESTAMP,
                response.timestamp()
        );

        assertEquals(
                401,
                response.status()
        );

        assertEquals(
                CODE,
                response.code()
        );

        assertEquals(
                MESSAGE,
                response.message()
        );

        assertEquals(
                PATH,
                response.path()
        );
    }


    // ==========================================
    // Timestamp validation
    // ==========================================

    @Test
    void shouldRejectNullTimestamp() {

        assertThrows(
                NullPointerException.class,

                () -> new ApiErrorResponse(
                        null,
                        401,
                        CODE,
                        MESSAGE,
                        PATH
                )
        );
    }


    // ==========================================
    // HTTP status validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            400,
            401,
            403,
            404,
            409,
            429,
            499,
            500,
            503,
            599
    })
    void shouldAcceptErrorStatus(int status) {

        ApiErrorResponse response =
                new ApiErrorResponse(
                        TIMESTAMP,
                        status,
                        CODE,
                        MESSAGE,
                        PATH
                );

        assertEquals(
                status,
                response.status()
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            100,
            200,
            204,
            302,
            399,
            600
    })
    void shouldRejectNonErrorStatus(int status) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        status,
                        CODE,
                        MESSAGE,
                        PATH
                )
        );
    }


    // ==========================================
    // Error code validation
    // ==========================================

    @Test
    void shouldRejectNullErrorCode() {

        assertThrows(
                NullPointerException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        null,
                        MESSAGE,
                        PATH
                )
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "authentication_failed",
            "Authentication_Failed",
            "ERROR-401",
            "ERROR CODE",
            "401_ERROR",
            "_ERROR",
            "ERROR\nCODE"
    })
    void shouldRejectInvalidErrorCode(String code) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        code,
                        MESSAGE,
                        PATH
                )
        );
    }


    @Test
    void shouldAcceptErrorCodeWithNumbers() {

        ApiErrorResponse response =
                new ApiErrorResponse(
                        TIMESTAMP,
                        500,
                        "ERROR_500",
                        MESSAGE,
                        PATH
                );

        assertEquals(
                "ERROR_500",
                response.code()
        );
    }


    @Test
    void shouldAcceptMaximumLengthErrorCode() {

        String maximumLengthCode =
                "A".repeat(64);

        ApiErrorResponse response =
                new ApiErrorResponse(
                        TIMESTAMP,
                        500,
                        maximumLengthCode,
                        MESSAGE,
                        PATH
                );

        assertEquals(
                64,
                response.code().length()
        );
    }


    @Test
    void shouldRejectOversizedErrorCode() {

        String oversizedCode =
                "A".repeat(65);

        assertThrows(
                IllegalArgumentException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        500,
                        oversizedCode,
                        MESSAGE,
                        PATH
                )
        );
    }


    // ==========================================
    // Message validation
    // ==========================================

    @Test
    void shouldRejectNullMessage() {

        assertThrows(
                NullPointerException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        CODE,
                        null,
                        PATH
                )
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n"
    })
    void shouldRejectBlankMessage(String message) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        CODE,
                        message,
                        PATH
                )
        );
    }


    // ==========================================
    // Request path validation
    // ==========================================

    @Test
    void shouldRejectNullPath() {

        assertThrows(
                NullPointerException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        CODE,
                        MESSAGE,
                        null
                )
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "api/v1/health",
            "https://example.com/api",
            "//example.com/api",
            "/api/v1/health?debug=true",
            "/api/v1/health#section",
            "/api/v1/\nhealth",
            "/api/v1/\thealth"
    })
    void shouldRejectInvalidRequestPath(String path) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new ApiErrorResponse(
                        TIMESTAMP,
                        401,
                        CODE,
                        MESSAGE,
                        path
                )
        );
    }


    @Test
    void shouldAcceptRootRequestPath() {

        ApiErrorResponse response =
                new ApiErrorResponse(
                        TIMESTAMP,
                        404,
                        "RESOURCE_NOT_FOUND",
                        "Resource was not found",
                        "/"
                );

        assertEquals(
                "/",
                response.path()
        );
    }


    // ==========================================
    // Record value semantics
    // ==========================================

    @Test
    void shouldCompareEquivalentResponsesByValue() {

        ApiErrorResponse first =
                createResponse();

        ApiErrorResponse second =
                createResponse();

        assertNotSame(first, second);

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }


    @Test
    void shouldDistinguishDifferentResponses() {

        ApiErrorResponse first =
                createResponse();

        ApiErrorResponse second =
                new ApiErrorResponse(
                        TIMESTAMP,
                        403,
                        "ACCESS_DENIED",
                        "Node access denied",
                        PATH
                );

        assertNotEquals(first, second);
    }


    // ==========================================
    // JSON serialization
    // ==========================================

    @Test
    void shouldSerializeExactlyFivePublicFields()
            throws Exception {

        ObjectMapper objectMapper =
                new ObjectMapper()
                        .registerModule(new JavaTimeModule())
                        .disable(
                                SerializationFeature
                                        .WRITE_DATES_AS_TIMESTAMPS
                        );

        String json =
                objectMapper.writeValueAsString(
                        createResponse()
                );

        JsonNode root =
                objectMapper.readTree(json);

        assertTrue(root.isObject());

        assertEquals(5, root.size());

        assertEquals(
                TIMESTAMP.toString(),
                root.get("timestamp").asText()
        );

        assertEquals(
                401,
                root.get("status").asInt()
        );

        assertEquals(
                CODE,
                root.get("code").asText()
        );

        assertEquals(
                MESSAGE,
                root.get("message").asText()
        );

        assertEquals(
                PATH,
                root.get("path").asText()
        );
    }
}
