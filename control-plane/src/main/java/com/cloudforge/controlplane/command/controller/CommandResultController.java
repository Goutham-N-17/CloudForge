package com.cloudforge.controlplane.command.controller;

import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.service.CommandResultService;

import com.cloudforge.controlplane.command.web.CommandResultRequestReader;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.server.ServletServerHttpRequest;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

/**
 * Authenticated HTTP endpoint for reporting
 * Node Agent command execution results.
 *
 * The controller is responsible only for HTTP
 * transport validation, credential extraction
 * and response construction.
 *
 * Authentication, execution authorization,
 * idempotent replay and transactional persistence
 * belong to CommandResultService.
 *
 * A successful acknowledgement is returned only
 * after the result transaction completes.
 */
@RestController
@RequestMapping(
        value = "/api/v1/agents",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class CommandResultController {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandResultService resultService;

    private final BearerCredentialExtractor credentialExtractor;

    private final CommandResultRequestReader requestReader;

    // ========================================================
    // B. Constructor injection
    // ========================================================

    public CommandResultController(
            CommandResultService resultService,
            BearerCredentialExtractor credentialExtractor,
            CommandResultRequestReader requestReader
    ) {

        this.resultService =
                Objects.requireNonNull(
                        resultService,
                        "Command result service is required"
                );

        this.credentialExtractor =
                Objects.requireNonNull(
                        credentialExtractor,
                        "Credential extractor is required"
                );

        this.requestReader =
                Objects.requireNonNull(
                        requestReader,
                        "Command result request reader is required"
                );
    }

    // ========================================================
    // C. Authenticated result reporting endpoint
    // ========================================================

    @PostMapping(
            value = "/{nodeId}/commands/{commandId}/result",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CommandResultResponse> reportResult(
            @PathVariable("nodeId") String nodeIdValue,
            @PathVariable("commandId") String commandIdValue,
            HttpServletRequest servletRequest
    ) {

        // Validate resource identifiers before
        // invoking the application service.

        UUID nodeId =
                requireCanonicalUuid(
                        nodeIdValue,
                        servletRequest
                );

        UUID commandId =
                requireCanonicalUuid(
                        commandIdValue,
                        servletRequest
                );

        // Extract the presented Bearer credential
        // using existing authentication infrastructure.

        String rawCredential =
                credentialExtractor.extract(
                        servletRequest
                );

        // Read and validate the bounded HTTP body.

        CommandResultRequest request =
                readRequest(servletRequest);

        // Delegate to exactly one application
        // service invocation.
        //
        // The service returns only after successful
        // completion of its result transaction.

        CommandResultResponse response =
                resultService.reportResult(
                        nodeId,
                        commandId,
                        rawCredential,
                        request
                );

        // Both newly accepted submissions and
        // identical authorized replays return HTTP 200.

        return ResponseEntity

                .ok()

                .cacheControl(
                        CacheControl.noStore()
                )

                .body(response);
    }

    // ========================================================
    // D. Bounded request reading
    // ========================================================

    private CommandResultRequest readRequest(
            HttpServletRequest servletRequest
    ) {

        try {

            return requestReader.read(
                    servletRequest.getInputStream(),
                    servletRequest.getContentLengthLong()
            );

        } catch (
                CommandResultRequestReader
                        .RequestTooLargeException exception
        ) {

            // Reuse the existing global HTTP
            // status exception handling convention.

            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "Command result request exceeds size limit"
            );

        } catch (
                IOException
                | IllegalArgumentException exception
        ) {

            // Do not expose parser diagnostics or
            // attach exceptions containing input data.

            throw invalidRequest(servletRequest);
        }
    }

    // ========================================================
    // E. Canonical path identifier validation
    // ========================================================

    private UUID requireCanonicalUuid(
            String value,
            HttpServletRequest servletRequest
    ) {

        if (value == null
                || value.length() != 36) {

            throw invalidRequest(servletRequest);
        }

        UUID identifier;

        try {

            identifier = UUID.fromString(value);

        } catch (IllegalArgumentException exception) {

            throw invalidRequest(servletRequest);
        }

        // Require the canonical lowercase UUID
        // representation used by the Node Agent.

        if (!identifier.toString().equals(value)) {

            throw invalidRequest(servletRequest);
        }

        return identifier;
    }

    // ========================================================
    // F. Sanitized HTTP request failure
    // ========================================================

    private HttpMessageNotReadableException invalidRequest(
            HttpServletRequest servletRequest
    ) {

        return new HttpMessageNotReadableException(
                "Invalid command result request",
                new ServletServerHttpRequest(
                        servletRequest
                )
        );
    }
}