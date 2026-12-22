package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.config.OperatorProperties;
import com.cloudforge.controlplane.security.SecretHasher;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Compares a token with the configured hash of the operator token.
 */
@Component
public class OperatorTokenVerifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(
            OperatorTokenVerifier.class
    );

    private final SecretHasher secretHasher;

    private final byte[] expectedHash;

    public OperatorTokenVerifier(
            SecretHasher secretHasher,
            OperatorProperties properties
    ) {
        this.secretHasher = secretHasher;
        this.expectedHash = bytes(properties.tokenHash());

        if (expectedHash.length == 0) {
            LOGGER.warn(
                    "No operator token is configured;"
                            + " no request is accepted as operator"
            );
        }
    }

    /**
     * @param token token in the format of the credential extractor
     */
    public boolean matches(String token) {

        // An empty expected hash never equals a computed one.
        return MessageDigest.isEqual(
                expectedHash,
                bytes(secretHasher.hash(token))
        );
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
