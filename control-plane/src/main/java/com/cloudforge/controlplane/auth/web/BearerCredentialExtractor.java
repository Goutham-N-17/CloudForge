
package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.Enumeration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class BearerCredentialExtractor {

    private static final int MAX_HEADER_LENGTH = 256;

    private static final Pattern BEARER_PATTERN =
            Pattern.compile(
                    "^Bearer +([A-Za-z0-9_-]{43})$",
                    Pattern.CASE_INSENSITIVE
            );

    private final SecretHasher secretHasher;


    public BearerCredentialExtractor(
            SecretHasher secretHasher
    ) {

        this.secretHasher = secretHasher;
    }


    public String extract(HttpServletRequest request) {

        if (request == null) {

            throw missingCredential();
        }

        Enumeration<String> headers =
                request.getHeaders(
                        HttpHeaders.AUTHORIZATION
                );

        if (headers == null
                || !headers.hasMoreElements()) {

            throw missingCredential();
        }

        String authorizationHeader =
                headers.nextElement();

        // Reject ambiguous authentication requests.

        if (headers.hasMoreElements()) {

            throw malformedCredential();
        }

        return parse(authorizationHeader);
    }


    private String parse(
            String authorizationHeader
    ) {

        if (authorizationHeader == null
                || authorizationHeader.isEmpty()) {

            throw missingCredential();
        }

        // Reject excessive input before parsing.

        if (authorizationHeader.length()
                > MAX_HEADER_LENGTH) {

            throw malformedCredential();
        }

        if (authorizationHeader.isBlank()) {

            throw missingCredential();
        }

        Matcher matcher =
                BEARER_PATTERN.matcher(
                        authorizationHeader
                );

        if (!matcher.matches()) {

            throw malformedCredential();
        }

        String credential = matcher.group(1);

        // Reuse the existing canonical Base64URL
        // credential validation implementation.

        if (!secretHasher.isValidSecretFormat(
                credential
        )) {

            throw malformedCredential();
        }

        return credential;
    }


    private AuthenticationException
            missingCredential() {

        return new AuthenticationException(

                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    private AuthenticationException
            malformedCredential() {

        return new AuthenticationException(

                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }
}
