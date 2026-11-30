
package com.cloudforge.controlplane.exception;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

public record ApiErrorResponse(

        Instant timestamp,

        int status,

        String code,

        String message,

        String path

) {

    private static final Pattern ERROR_CODE_PATTERN =
            Pattern.compile("[A-Z][A-Z0-9_]{0,63}");


    public ApiErrorResponse {

        // Validate the error timestamp.

        Objects.requireNonNull(
                timestamp,
                "Error timestamp is required"
        );


        // Only client and server error statuses are allowed.

        if (status < 400 || status > 599) {

            throw new IllegalArgumentException(
                    "HTTP error status must be between 400 and 599"
            );
        }


        // Validate the machine-readable error code.

        Objects.requireNonNull(
                code,
                "Error code is required"
        );

        if (!ERROR_CODE_PATTERN.matcher(code).matches()) {

            throw new IllegalArgumentException(
                    "Invalid API error code"
            );
        }


        // Validate the public error message.

        Objects.requireNonNull(
                message,
                "Error message is required"
        );

        if (message.isBlank()) {

            throw new IllegalArgumentException(
                    "Error message must not be blank"
            );
        }


        // Validate the request path.

        Objects.requireNonNull(
                path,
                "Request path is required"
        );

        if (path.isBlank()
                || !path.startsWith("/")
                || path.startsWith("//")
                || path.contains("?")
                || path.contains("#")
                || path.codePoints().anyMatch(
                        Character::isISOControl
                )) {

            throw new IllegalArgumentException(
                    "Invalid request path"
            );
        }
    }
}
