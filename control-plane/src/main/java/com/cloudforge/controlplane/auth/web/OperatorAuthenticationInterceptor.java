package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.OperatorAuthenticationException;
import com.cloudforge.controlplane.config.OperatorProperties;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Requires the operator token before a request body is read.
 *
 * Node credentials do not grant access, and the operator token
 * does not authenticate a node.
 */
@Component
public class OperatorAuthenticationInterceptor
        implements HandlerInterceptor {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            OperatorAuthenticationInterceptor.class
    );

    private final BearerCredentialExtractor credentialExtractor;

    private final SecretHasher secretHasher;

    private final byte[] expectedHash;

    public OperatorAuthenticationInterceptor(
            BearerCredentialExtractor credentialExtractor,
            SecretHasher secretHasher,
            OperatorProperties properties
    ) {
        this.credentialExtractor = credentialExtractor;
        this.secretHasher = secretHasher;
        this.expectedHash = bytes(properties.tokenHash());

        if (expectedHash.length == 0) {
            LOGGER.warn(
                    "No operator token is configured;"
                            + " the deployment API refuses all requests"
            );
        }
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        String token;

        try {
            token = credentialExtractor.extract(request);
        } catch (AuthenticationException exception) {
            throw new OperatorAuthenticationException();
        }

        // An empty expected hash never equals a computed one.
        if (!MessageDigest.isEqual(
                expectedHash,
                bytes(secretHasher.hash(token))
        )) {
            throw new OperatorAuthenticationException();
        }

        return true;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
