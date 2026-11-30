
package com.cloudforge.controlplane.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for Spring-managed CloudForge
 * security components.
 *
 * Verifies component discovery, dependency injection,
 * singleton scope and interoperability.
 *
 * Uses the existing CloudForge test database profile.
 */
@SpringBootTest
@ActiveProfiles("test")
class SecurityComponentsIntegrationTest {

    private final ApplicationContext applicationContext;

    private final SecretGenerator secretGenerator;

    private final SecretHasher secretHasher;


    @Autowired
    SecurityComponentsIntegrationTest(
            ApplicationContext applicationContext,
            SecretGenerator secretGenerator,
            SecretHasher secretHasher
    ) {

        this.applicationContext = applicationContext;

        this.secretGenerator = secretGenerator;

        this.secretHasher = secretHasher;
    }


    // ==============================
    // 1. Component discovery
    // ==============================

    @Test
    @DisplayName("Spring must discover the SecretGenerator component")
    void shouldDiscoverSecretGeneratorBean() {

        assertNotNull(secretGenerator);

        assertEquals(
                1,
                applicationContext
                        .getBeansOfType(SecretGenerator.class)
                        .size()
        );

        assertSame(
                secretGenerator,
                applicationContext.getBean(
                        SecretGenerator.class
                )
        );
    }


    @Test
    @DisplayName("Spring must discover the SecretHasher component")
    void shouldDiscoverSecretHasherBean() {

        assertNotNull(secretHasher);

        assertEquals(
                1,
                applicationContext
                        .getBeansOfType(SecretHasher.class)
                        .size()
        );

        assertSame(
                secretHasher,
                applicationContext.getBean(
                        SecretHasher.class
                )
        );
    }


    // ==============================
    // 2. Bean scope
    // ==============================

    @Test
    @DisplayName("Security components must use singleton scope")
    void shouldReuseSingletonSecurityComponents() {

        String[] generatorBeans =
                applicationContext.getBeanNamesForType(
                        SecretGenerator.class
                );

        String[] hasherBeans =
                applicationContext.getBeanNamesForType(
                        SecretHasher.class
                );

        assertEquals(1, generatorBeans.length);

        assertEquals(1, hasherBeans.length);

        assertTrue(
                applicationContext.isSingleton(
                        generatorBeans[0]
                )
        );

        assertTrue(
                applicationContext.isSingleton(
                        hasherBeans[0]
                )
        );

        assertSame(
                applicationContext.getBean(
                        SecretGenerator.class
                ),
                applicationContext.getBean(
                        SecretGenerator.class
                )
        );

        assertSame(
                applicationContext.getBean(
                        SecretHasher.class
                ),
                applicationContext.getBean(
                        SecretHasher.class
                )
        );
    }


    // ==============================
    // 3. Combined security pipeline
    // ==============================

    @Test
    @DisplayName("Injected components must generate and hash valid secrets")
    void shouldGenerateAndHashSecretsTogether() {

        for (int i = 0; i < 100; i++) {

            String rawSecret =
                    secretGenerator.generateSecret();

            assertNotNull(rawSecret);

            assertEquals(
                    43,
                    rawSecret.length()
            );

            assertTrue(
                    secretHasher.isValidSecretFormat(
                            rawSecret
                    ),
                    "Generated secret failed validation"
            );

            String hash =
                    secretHasher.hash(rawSecret);

            assertNotNull(hash);

            assertEquals(
                    64,
                    hash.length()
            );

            assertTrue(
                    hash.matches("[0-9a-f]{64}"),
                    "Hash format is invalid"
            );

            assertTrue(
                    hash.equals(
                            secretHasher.hash(rawSecret)
                    ),
                    "Hashing is not deterministic"
            );

            assertFalse(
                    rawSecret.equals(hash),
                    "Hash must not equal the raw secret"
            );
        }
    }


    // ==============================
    // 4. Invalid input handling
    // ==============================

    @Test
    @DisplayName("Injected hasher must reject malformed secrets safely")
    void shouldRejectMalformedSecretsThroughInjectedBean() {

        String malformedSecret =
                "DEMO_INVALID_SECRET_NOT_REAL";

        assertFalse(
                secretHasher.isValidSecretFormat(
                        malformedSecret
                )
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> secretHasher.hash(
                                malformedSecret
                        )
                );

        assertEquals(
                "Invalid secret format",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains(malformedSecret),
                "Exception exposed sensitive input"
        );
    }
}
