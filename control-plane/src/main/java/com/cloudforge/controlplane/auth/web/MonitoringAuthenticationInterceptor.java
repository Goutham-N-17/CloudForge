package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.MonitoringAuthenticationException;
import com.cloudforge.controlplane.config.MonitoringProperties;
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
 * Requires the monitoring token for the metrics of the platform.
 *
 * The monitoring token grants no operator, project, gateway or node
 * access, and none of their tokens grants access to the metrics.
 */
@Component
public class MonitoringAuthenticationInterceptor
        implements HandlerInterceptor {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            MonitoringAuthenticationInterceptor.class
    );

    private final BearerCredentialExtractor credentialExtractor;

    private final SecretHasher secretHasher;

    private final byte[] expectedHash;

    public MonitoringAuthenticationInterceptor(
            BearerCredentialExtractor credentialExtractor,
            SecretHasher secretHasher,
            MonitoringProperties properties
    ) {
        this.credentialExtractor = credentialExtractor;
        this.secretHasher = secretHasher;
        this.expectedHash = bytes(properties.tokenHash());

        if (expectedHash.length == 0) {
            LOGGER.warn(
                    "No monitoring token is configured;"
                            + " the metrics refuse all requests"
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
            throw new MonitoringAuthenticationException();
        }

        // An empty expected hash never equals a computed one.
        if (!MessageDigest.isEqual(
                expectedHash,
                bytes(secretHasher.hash(token))
        )) {
            throw new MonitoringAuthenticationException();
        }

        return true;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
