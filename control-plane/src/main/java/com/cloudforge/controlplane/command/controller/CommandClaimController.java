package com.cloudforge.controlplane.command.controller;

import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;
import com.cloudforge.controlplane.command.service.CommandClaimService;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticated HTTP endpoint for Node Agent
 * command polling.
 *
 * Allocates at most one eligible command per request.
 *
 * Command allocation is committed before the
 * response is returned to the Agent.
 */
@RestController
@RequestMapping(
        value = "/api/v1/agents",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class CommandClaimController {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandClaimService claimService;

    private final BearerCredentialExtractor credentialExtractor;

    private final ObjectReader requestReader;

    private static final int MAX_REQUEST_BODY_BYTES = 1024;

    // ========================================================
    // B. Constructor injection
    // ========================================================

    public CommandClaimController(
            CommandClaimService claimService,
            BearerCredentialExtractor credentialExtractor,
            ObjectMapper objectMapper
    ) {

        this.claimService =
                Objects.requireNonNull(claimService);

        this.credentialExtractor =
                Objects.requireNonNull(credentialExtractor);

        Objects.requireNonNull(objectMapper);

        // Configure strict parsing without modifying
        // the shared application ObjectMapper.

        this.requestReader =
                objectMapper.readerFor(JsonNode.class)

                        .with(
                                DeserializationFeature
                                        .FAIL_ON_READING_DUP_TREE_KEY
                        )

                        .with(
                                DeserializationFeature
                                        .FAIL_ON_TRAILING_TOKENS
                        );
    }

    // ========================================================
    // C. Authenticated command claiming endpoint
    // ========================================================

    @PostMapping(
        value = "/{nodeId}/commands/claim",
        consumes = MediaType.APPLICATION_JSON_VALUE
)
public ResponseEntity<CommandClaimResponse> claim(
        @PathVariable("nodeId") UUID nodeId,
        HttpServletRequest servletRequest
) {

    String rawCredential =
            credentialExtractor.extract(servletRequest);

    byte[] requestBody =
            readBoundedRequestBody(servletRequest);

    CommandClaimRequest request =
            parseRequest(
                    requestBody,
                    servletRequest
            );

    Optional<CommandClaimResponse> result =
            claimService.claim(
                    nodeId,
                    rawCredential,
                    request
            );

    if (result.isEmpty()) {

        return ResponseEntity
                .noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    return ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .body(result.get());
}

    // ========================================================
    // D. Strict request parsing
    // ========================================================

    private byte[] readBoundedRequestBody(
        HttpServletRequest servletRequest
) {

    long declaredLength =
            servletRequest.getContentLengthLong();

    // Reject oversized declared lengths before reading.

    if (declaredLength > MAX_REQUEST_BODY_BYTES) {

        throw payloadTooLarge();
    }

    byte[] requestBody;

    try {

        requestBody =
                servletRequest.getInputStream()
                        .readNBytes(
                                MAX_REQUEST_BODY_BYTES + 1
                        );

    } catch (IOException exception) {

        throw invalidRequest(servletRequest);
    }

    // Enforce the actual size even when Content-Length
    // is unavailable.

    if (requestBody.length > MAX_REQUEST_BODY_BYTES) {

        throw payloadTooLarge();
    }

    return requestBody;
}

private ResponseStatusException payloadTooLarge() {

    return new ResponseStatusException(
            HttpStatus.PAYLOAD_TOO_LARGE,
            "Command claim request exceeds size limit"
    );
}

    private CommandClaimRequest parseRequest(
            byte[] requestBody,
            HttpServletRequest servletRequest
    ) {

        if (requestBody == null
                || requestBody.length == 0) {

            throw invalidRequest(servletRequest);
        }

        JsonNode body;

        try {

            body = requestReader.readValue(
                    requestBody
            );

        } catch (IOException exception) {

            // Never expose parser diagnostics containing
            // untrusted request content.

            throw invalidRequest(servletRequest);
        }

        // Require exactly one supported field.

        if (body == null
                || !body.isObject()
                || body.size() != 1
                || !body.has("registrationEpoch")) {

            throw invalidRequest(servletRequest);
        }

        JsonNode epoch =
                body.get("registrationEpoch");

        // Prevent scalar coercion, floating-point
        // conversion and signed long overflow.

        if (!epoch.isIntegralNumber()
                || !epoch.canConvertToLong()
                || epoch.longValue() <= 0) {

            throw invalidRequest(servletRequest);
        }

        return new CommandClaimRequest(
                epoch.longValue()
        );
    }

    // ========================================================
    // E. Sanitized request failure
    // ========================================================

    private HttpMessageNotReadableException invalidRequest(
            HttpServletRequest servletRequest
    ) {

        return new HttpMessageNotReadableException(
                "Invalid command claim request",
                new ServletServerHttpRequest(
                        servletRequest
                )
        );
    }
}