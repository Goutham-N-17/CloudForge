
package com.cloudforge.controlplane.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CloudForge secret validation
 * and SHA-256 hashing.
 *
 * These tests do not require Spring Boot
 * or a PostgreSQL database.
 */
class SecretHasherTest {

    private final SecretHasher hasher =
            new SecretHasher();

    private final SecretGenerator generator =
            new SecretGenerator();

    /**
     * Canonical Base64URL representation of
     * 32 zero bytes.
     *
     * This is a public test fixture,
     * not a usable CloudForge credential.
     */
    private static final String SECRET_A =
            "A".repeat(43);

    private static final String SECRET_B =
            "A".repeat(42) + "E";

    /**
     * Independently calculated SHA-256 hashes
     * of the UTF-8 encoded test fixtures.
     */
    private static final String EXPECTED_HASH_A =
            "0f007385b6f9d4b7eeb2748605afe1a9"
            + "84a0a3bfa3f014d09e2a784ce9e5cd1a";

    private static final String EXPECTED_HASH_B =
            "1aeb305eae63ed6eac9ab26d46ef146ad"
            + "48f5ae59c608cd41115ec4b19b5cd72";


    // ==============================
    // 1. Known SHA-256 test vector
    // ==============================

    @Test
    @DisplayName("Hash must match independently calculated SHA-256 vector")
    void shouldMatchKnownHashVector() {

        String actualHash = hasher.hash(SECRET_A);

        assertEquals(
                EXPECTED_HASH_A,
                actualHash
        );
    }


    // ==============================
    // 2. Hashing correctness
    // ==============================

    @Test
    @DisplayName("Same secret must produce the same hash")
    void shouldProduceDeterministicHash() {

        String first = hasher.hash(SECRET_A);

        String second = hasher.hash(SECRET_A);

        assertTrue(
                first.equals(second),
                "Hashing is not deterministic"
        );
    }


    @Test
    @DisplayName("Different secrets should produce different hashes")
    void shouldProduceDifferentHashes() {

        String first = hasher.hash(SECRET_A);

        String second = hasher.hash(SECRET_B);

        assertFalse(
                first.equals(second),
                "Different test secrets produced identical hashes"
        );
    }


    @Test
    @DisplayName("Hash must contain exactly 64 lowercase hexadecimal characters")
    void shouldProduceDatabaseCompatibleHash() {

        String hash = hasher.hash(
                generator.generateSecret()
        );

        assertNotNull(hash);

        assertEquals(
                64,
                hash.length()
        );

        assertTrue(
                hash.matches("[0-9a-f]{64}"),
                "Hash format is incompatible with database constraints"
        );
    }


    // ==============================
    // 3. Valid secret formats
    // ==============================

    @Test
    @DisplayName("Generated secret must pass format validation")
    void shouldAcceptGeneratedSecret() {

        String secret = generator.generateSecret();

        assertTrue(
                hasher.isValidSecretFormat(secret)
        );
    }


    @Test
    @DisplayName("Canonical zero-byte fixture must pass format validation")
    void shouldAcceptCanonicalSecret() {

        assertTrue(
                hasher.isValidSecretFormat(SECRET_A)
        );

        assertTrue(
                hasher.isValidSecretFormat(SECRET_B)
        );
    }


    // ==============================
    // 4. Invalid secret formats
    // ==============================

    static Stream<String> malformedSecrets() {

        return Stream.of(

                // Null and empty values
                null,
                "",

                // Incorrect lengths
                "A".repeat(42),
                "A".repeat(44),

                // Padding
                SECRET_A + "=",

                // Whitespace
                " " + SECRET_A,
                SECRET_A + " ",
                "A".repeat(21) + " " + "A".repeat(21),

                // Standard Base64 characters
                "+" + SECRET_A.substring(1),
                "/" + SECRET_A.substring(1),

                // Unicode
                "\u00E9" + SECRET_A.substring(1),

                // Control character
                "\n" + SECRET_A.substring(1)
        );
    }


    @ParameterizedTest(name = "Malformed secret case {index}")
    @MethodSource("malformedSecrets")
    @DisplayName("Malformed secrets must be rejected")
    void shouldRejectMalformedSecrets(String secret) {

        assertFalse(
                hasher.isValidSecretFormat(secret),
                "Malformed secret passed format validation"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(secret)
        );
    }


    // ==============================
    // 5. Canonical encoding
    // ==============================

    @Test
    @DisplayName("Non-canonical Base64URL secret must be rejected")
    void shouldRejectNonCanonicalEncoding() {

        String nonCanonical =
                "A".repeat(42) + "B";

        // Passes basic alphabet and length checks.

        assertTrue(
                nonCanonical.matches(
                        "[A-Za-z0-9_-]{43}"
                )
        );

        // Must fail strict canonical validation.

        assertFalse(
                hasher.isValidSecretFormat(nonCanonical)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> hasher.hash(nonCanonical)
        );
    }


    // ==============================
    // 6. Safe exception handling
    // ==============================

    @Test
    @DisplayName("Null secret must produce a controlled exception")
    void shouldRejectNullWithSafeException() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> hasher.hash(null)
                );

        assertEquals(
                "Invalid secret format",
                exception.getMessage()
        );
    }


    @Test
    @DisplayName("Validation exception must not expose the submitted secret")
    void shouldNotExposeSecretInException() {

        String sensitiveInput =
                "DEMO_SENSITIVE_INPUT_NOT_REAL";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> hasher.hash(sensitiveInput)
                );

        assertNotNull(exception.getMessage());

        assertFalse(
                exception.getMessage()
                        .contains(sensitiveInput),
                "Exception exposed submitted secret"
        );

        assertEquals(
                "Invalid secret format",
                exception.getMessage()
        );
    }


    // ==============================
    // 7. Concurrent hashing
    // ==============================

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("Shared hasher must produce correct results under concurrent use")
    void shouldHashSecretsConcurrently()
            throws Exception {

        int workerCount = 8;

        int operationsPerWorker = 125;

        int expectedOperations =
                workerCount * operationsPerWorker;

        ExecutorService executor =
                Executors.newFixedThreadPool(workerCount);

        try {

            List<Callable<Integer>> tasks =
                    new ArrayList<>();

            for (int i = 0; i < workerCount; i++) {

                tasks.add(() -> {

                    int completed = 0;

                    for (int j = 0;
                         j < operationsPerWorker;
                         j++) {

                        boolean useFirstSecret =
                                j % 2 == 0;

                        String secret =
                                useFirstSecret
                                        ? SECRET_A
                                        : SECRET_B;

                        String expectedHash =
                                useFirstSecret
                                        ? EXPECTED_HASH_A
                                        : EXPECTED_HASH_B;

                        assertTrue(
                                hasher.isValidSecretFormat(secret)
                        );

                        String actualHash =
                                hasher.hash(secret);

                        assertTrue(
                                expectedHash.equals(actualHash),
                                "Concurrent hashing produced an incorrect digest"
                        );

                        completed++;
                    }

                    return completed;
                });
            }

            List<Future<Integer>> futures =
                    executor.invokeAll(
                            tasks,
                            20,
                            TimeUnit.SECONDS
                    );

            int completedOperations = 0;

            for (Future<Integer> future : futures) {

                assertFalse(
                        future.isCancelled(),
                        "Concurrent hashing timed out"
                );

                completedOperations += future.get();
            }

            assertEquals(
                    expectedOperations,
                    completedOperations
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
}
