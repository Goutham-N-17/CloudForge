package com.cloudforge.controlplane.command.web;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Reads bounded and strictly validated HTTP command
 * result submission bodies.
 *
 * Authentication and lifecycle validation belong
 * to subsequent application layers.
 */
@Component
public final class CommandResultRequestReader {

    // ========================================================
    // A. Request contract
    // ========================================================

    private static final int MAX_REQUEST_BYTES =
            CommandLimits.MAX_RESULT_REQUEST_BYTES;

    private static final Set<String> REQUIRED_FIELDS =
            Set.of(
                    "attemptId",
                    "registrationEpoch",
                    "leaseToken",
                    "status",
                    "result",
                    "errorCode",
                    "errorMessage"
            );

    private static final String INVALID_REQUEST_MESSAGE =
            "Invalid command result request";

    // ========================================================
    // B. Dependencies
    // ========================================================

    private final ObjectReader reader;

    // ========================================================
    // C. Constructor
    // ========================================================

    public CommandResultRequestReader(
            ObjectMapper objectMapper
    ) {

        Objects.requireNonNull(
                objectMapper,
                "Object mapper is required"
        );

        this.reader = objectMapper

                .readerFor(JsonNode.class)

                .with(
                        JsonParser.Feature
                                .STRICT_DUPLICATE_DETECTION
                )

                .with(
                        DeserializationFeature
                                .FAIL_ON_TRAILING_TOKENS
                );
    }

    // ========================================================
    // D. Public request-reading operation
    // ========================================================

    public CommandResultRequest read(
            InputStream inputStream,
            long contentLength
    ) {

        if (inputStream == null
                || contentLength < -1) {

            throw invalidRequest();
        }

        // Reject oversized declared content lengths
        // without reading the request body.

        if (contentLength > MAX_REQUEST_BYTES) {

            throw new RequestTooLargeException();
        }

        byte[] body = null;

        try {

            // Reading one additional byte allows us
            // to detect oversized streaming requests.

            body = inputStream.readNBytes(
                    MAX_REQUEST_BYTES + 1
            );

            if (body.length > MAX_REQUEST_BYTES) {

                throw new RequestTooLargeException();
            }

            if (!CommandLimits
                    .isValidResultRequestSize(
                            body.length
                    )) {

                throw invalidRequest();
            }

            // A known content length must agree with
            // the actual bytes received.

            if (contentLength >= 0
                    && contentLength != body.length) {

                throw invalidRequest();
            }

            String json = decodeUtf8(body);

            JsonNode root = reader.readValue(json);

            return parseRequest(root);

        } catch (RequestTooLargeException exception) {

            throw exception;

        } catch (IOException
                 | IllegalArgumentException exception) {

            // Do not attach parsing exceptions because
            // their messages can contain submitted secrets.

            throw invalidRequest();

        } finally {

            if (body != null) {

                Arrays.fill(body, (byte) 0);
            }
        }
    }

    // ========================================================
    // E. Strict UTF-8 decoding
    // ========================================================

    private String decodeUtf8(byte[] body)
            throws CharacterCodingException {

        String decoded =
                StandardCharsets.UTF_8

                        .newDecoder()

                        .onMalformedInput(
                                CodingErrorAction.REPORT
                        )

                        .onUnmappableCharacter(
                                CodingErrorAction.REPORT
                        )

                        .decode(
                                ByteBuffer.wrap(body)
                        )

                        .toString();

        // CloudForge's HTTP JSON contract does not
        // permit a leading byte-order mark.

        if (decoded.isBlank()
                || decoded.charAt(0) == '\uFEFF') {

            throw invalidRequest();
        }

        return decoded;
    }

    // ========================================================
    // F. Root object validation
    // ========================================================

    private CommandResultRequest parseRequest(
            JsonNode root
    ) {

        if (root == null
                || !root.isObject()
                || root.size() != REQUIRED_FIELDS.size()) {

            throw invalidRequest();
        }

        for (String field : REQUIRED_FIELDS) {

            // Explicit JSON null is permitted for
            // optional fields, but omission is not.

            if (!root.has(field)) {

                throw invalidRequest();
            }
        }

        UUID attemptId =
                requireUuid(root.get("attemptId"));

        long registrationEpoch =
                requirePositiveLong(
                        root.get("registrationEpoch")
                );

        String leaseToken =
                requireText(root.get("leaseToken"));

        CommandAttemptStatus status =
                requireStatus(root.get("status"));

        JsonNode result =
                optionalObject(root.get("result"));

        String errorCode =
                optionalText(root.get("errorCode"));

        String errorMessage =
                optionalText(root.get("errorMessage"));

        return new CommandResultRequest(
                attemptId,
                registrationEpoch,
                leaseToken,
                status,
                result,
                errorCode,
                errorMessage
        );
    }

    // ========================================================
    // G. Canonical UUID validation
    // ========================================================

    private UUID requireUuid(JsonNode value) {

        String text = requireText(value);

        UUID uuid = UUID.fromString(text);

        if (!uuid.toString().equals(text)) {

            throw invalidRequest();
        }

        return uuid;
    }

    // ========================================================
    // H. Strict numeric validation
    // ========================================================

    private long requirePositiveLong(
            JsonNode value
    ) {

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()) {

            throw invalidRequest();
        }

        long number = value.longValue();

        if (number <= 0) {

            throw invalidRequest();
        }

        return number;
    }

    // ========================================================
    // I. Required text validation
    // ========================================================

    private String requireText(JsonNode value) {

        if (value == null
                || !value.isTextual()) {

            throw invalidRequest();
        }

        String text = value.textValue();

        if (text.isBlank()) {

            throw invalidRequest();
        }

        return text;
    }

    // ========================================================
    // J. Execution status validation
    // ========================================================

    private CommandAttemptStatus requireStatus(
            JsonNode value
    ) {

        String text = requireText(value);

        CommandAttemptStatus status =
                CommandAttemptStatus.valueOf(text);

        if (status != CommandAttemptStatus.SUCCEEDED
                && status != CommandAttemptStatus.FAILED) {

            throw invalidRequest();
        }

        return status;
    }

    // ========================================================
    // K. Optional text validation
    // ========================================================

    private String optionalText(JsonNode value) {

        if (value == null) {

            throw invalidRequest();
        }

        if (value.isNull()) {

            return null;
        }

        return requireText(value);
    }

    // ========================================================
    // L. Optional result object validation
    // ========================================================

    private JsonNode optionalObject(JsonNode value) {

        if (value == null) {

            throw invalidRequest();
        }

        if (value.isNull()) {

            return null;
        }

        if (!value.isObject()) {

            throw invalidRequest();
        }

        return value;
    }

    // ========================================================
    // M. Sanitized exception construction
    // ========================================================

    private static IllegalArgumentException invalidRequest() {

        return new IllegalArgumentException(
                INVALID_REQUEST_MESSAGE,
                null
        );
    }

    // ========================================================
    // N. Oversized HTTP request exception
    // ========================================================

    public static final class RequestTooLargeException
            extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        public RequestTooLargeException() {

            super(
                    "Command result request exceeds maximum size",
                    null
            );
        }
    }
}