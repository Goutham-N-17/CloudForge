package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.GatewayAuthenticationException;
import com.cloudforge.controlplane.config.GatewayProperties;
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
 * Requires the gateway token for the read API of the gateway.
 *
 * The gateway token grants no operator or node access, and the
 * operator token and node credentials grant no gateway access.
 */
@Component
public class GatewayAuthenticationInterceptor
        implements HandlerInterceptor {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            GatewayAuthenticationInterceptor.class
    );

    private final BearerCredentialExtractor credentialExtractor;

    private final SecretHasher secretHasher;

    private final byte[] expectedHash;

    public GatewayAuthenticationInterceptor(
            BearerCredentialExtractor credentialExtractor,
            SecretHasher secretHasher,
            GatewayProperties properties
    ) {
        this.credentialExtractor = credentialExtractor;
        this.secretHasher = secretHasher;
        this.expectedHash = bytes(properties.tokenHash());

        if (expectedHash.length == 0) {
            LOGGER.warn(
                    "No gateway token is configured;"
                            + " the gateway API refuses all requests"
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
            throw new GatewayAuthenticationException();
        }

        // An empty expected hash never equals a computed one.
        if (!MessageDigest.isEqual(
                expectedHash,
                bytes(secretHasher.hash(token))
        )) {
            throw new GatewayAuthenticationException();
        }

        return true;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
