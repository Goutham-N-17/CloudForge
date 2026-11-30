
package com.cloudforge.controlplane.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CloudForge's cryptographically
 * secure opaque secret generator.
 *
 * These tests do not require Spring Boot or PostgreSQL.
 */
class SecretGeneratorTest {

    private final SecretGenerator generator =
            new SecretGenerator();

    private static final Base64.Encoder ENCODER =
            Base64.getUrlEncoder().withoutPadding();

    private static final Base64.Decoder DECODER =
            Base64.getUrlDecoder();


    // ==============================
    // 1. Basic generation
    // ==============================

    @Test
    @DisplayName("Generated secret must not be null")
    void shouldGenerateNonNullSecret() {

        String secret = generator.generateSecret();

        assertNotNull(secret);
    }


    @Test
    @DisplayName("Generated secret must contain exactly 43 characters")
    void shouldGenerateCorrectSecretLength() {

        String secret = generator.generateSecret();

        assertEquals(
                43,
                secret.length()
        );
    }


    @Test
    @DisplayName("Generated secret must use the Base64URL alphabet")
    void shouldUseUrlSafeAlphabet() {

        String secret = generator.generateSecret();

        assertTrue(
                secret.matches("[A-Za-z0-9_-]{43}"),
                "Generated secret contains invalid characters"
        );
    }


    @Test
    @DisplayName("Generated secret must not contain padding")
    void shouldGenerateSecretWithoutPadding() {

        String secret = generator.generateSecret();

        assertFalse(
                secret.contains("="),
                "Generated secret contains padding"
        );
    }


    // ==============================
    // 2. Binary representation
    // ==============================

    @Test
    @DisplayName("Decoded secret must contain exactly 32 bytes")
    void shouldGenerateCorrectDecodedLength() {

        String secret = generator.generateSecret();

        byte[] decoded = DECODER.decode(secret);

        try {

            assertEquals(32, decoded.length);

        } finally {

            Arrays.fill(decoded, (byte) 0);
        }
    }


    @Test
    @DisplayName("Generated secret must have canonical Base64URL encoding")
    void shouldGenerateCanonicalEncoding() {

        String secret = generator.generateSecret();

        assertCanonicalSecret(secret);
    }


    // ==============================
    // 3. Uniqueness
    // ==============================

    @Test
    @DisplayName("Consecutive generation should produce different secrets")
    void shouldGenerateDifferentConsecutiveSecrets() {

        String first = generator.generateSecret();

        String second = generator.generateSecret();

        assertFalse(
                first.equals(second),
                "Consecutive secrets must not be identical"
        );
    }


    @Test
    @DisplayName("Repeated generation should produce 1000 valid distinct secrets")
    void shouldGenerateUniqueSecretsRepeatedly() {

        Set<String> generatedSecrets = new HashSet<>();

        for (int i = 0; i < 1000; i++) {

            String secret = generator.generateSecret();

            assertCanonicalSecret(secret);

            assertTrue(
                    generatedSecrets.add(secret),
                    "Duplicate secret detected"
            );
        }

        assertEquals(
                1000,
                generatedSecrets.size()
        );
    }


    // ==============================
    // 4. Concurrent generation
    // ==============================

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("Shared generator should support concurrent secret generation")
    void shouldGenerateSecretsConcurrently()
            throws Exception {

        int workerCount = 8;

        int secretsPerWorker = 125;

        int expectedTotal =
                workerCount * secretsPerWorker;

        ExecutorService executor =
                Executors.newFixedThreadPool(workerCount);

        try {

            List<Callable<List<String>>> tasks =
                    new ArrayList<>();

            for (int i = 0; i < workerCount; i++) {

                tasks.add(() -> {

                    List<String> localSecrets =
                            new ArrayList<>();

                    for (int j = 0;
                         j < secretsPerWorker;
                         j++) {

                        String secret =
                                generator.generateSecret();

                        assertCanonicalSecret(secret);

                        localSecrets.add(secret);
                    }

                    return localSecrets;
                });
            }

            List<Future<List<String>>> futures =
                    executor.invokeAll(
                            tasks,
                            20,
                            TimeUnit.SECONDS
                    );

            Set<String> allSecrets = new HashSet<>();

            for (Future<List<String>> future : futures) {

                assertFalse(
                        future.isCancelled(),
                        "Concurrent generation timed out"
                );

                List<String> generated =
                        future.get();

                assertEquals(
                        secretsPerWorker,
                        generated.size()
                );

                for (String secret : generated) {

                    assertTrue(
                            allSecrets.add(secret),
                            "Duplicate concurrent secret detected"
                    );
                }
            }

            assertEquals(
                    expectedTotal,
                    allSecrets.size()
            );

        } finally {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    ),
                    "Executor did not terminate"
            );
        }
    }


    // ==============================
    // 5. Shared verification helper
    // ==============================

    private static void assertCanonicalSecret(
            String secret
    ) {

        assertNotNull(secret);

        assertEquals(43, secret.length());

        assertTrue(
                secret.matches("[A-Za-z0-9_-]{43}"),
                "Secret alphabet is invalid"
        );

        byte[] decoded = DECODER.decode(secret);

        try {

            assertEquals(
                    32,
                    decoded.length
            );

            assertTrue(
                    secret.equals(
                            ENCODER.encodeToString(decoded)
                    ),
                    "Secret encoding is not canonical"
            );

        } finally {

            Arrays.fill(decoded, (byte) 0);
        }
    }
}
