package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.config.AgentConfig;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class EnrollmentInputTest {

    private static final String TOKEN_VARIABLE =
            "CLOUDFORGE_ENROLLMENT_TOKEN";

    // Fictional test secrets only.
    // These must never be used for real enrollment.

    private static final String VALID_TOKEN =
            "A".repeat(43);

    private static final String ALTERNATIVE_TOKEN =
            "Z".repeat(42) + "A";

    // ==========================================
    // Environment variable contract
    // ==========================================

    @Test
    void shouldExposeCorrectEnvironmentVariableName() {

        assertEquals(
                TOKEN_VARIABLE,
                EnrollmentInput.ENVIRONMENT_VARIABLE
        );
    }

    // ==========================================
    // Constructor validation
    // ==========================================

    @Test
    void shouldAcceptValidEnrollmentToken() {

        EnrollmentInput input =
                new EnrollmentInput(VALID_TOKEN);

        assertEquals(
                VALID_TOKEN,
                input.enrollmentToken()
        );
    }

    @Test
    void shouldPreserveExactTokenValue() {

        EnrollmentInput input =
                new EnrollmentInput(ALTERNATIVE_TOKEN);

        assertEquals(
                ALTERNATIVE_TOKEN,
                input.enrollmentToken()
        );
    }

    @Test
    void shouldRejectNullToken() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new EnrollmentInput(null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "invalid-token",
            "not-a-cloudforge-secret",
            "\u0000"
    })
    void shouldRejectMalformedConstructorInput(
            String token
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new EnrollmentInput(token)
        );
    }

    @Test
    void shouldRejectNoncanonicalToken() {

        String token =
                "A".repeat(42) + "B";

        assertThrows(
                IllegalArgumentException.class,

                () -> new EnrollmentInput(token)
        );
    }

    // ==========================================
    // Environment loading
    // ==========================================

    @Test
    void shouldReturnEmptyWhenTokenIsAbsent() {

        Optional<EnrollmentInput> input =
                EnrollmentInput.fromEnvironment(
                        Map.of()
                );

        assertTrue(input.isEmpty());
    }

    @Test
    void shouldLoadValidTokenFromEnvironment() {

        Optional<EnrollmentInput> result =
                EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                VALID_TOKEN
                        )
                );

        assertTrue(result.isPresent());

        assertEquals(
                VALID_TOKEN,
                result.orElseThrow()
                        .enrollmentToken()
        );
    }

    @Test
    void shouldIgnoreUnrelatedEnvironmentVariables() {

        Optional<EnrollmentInput> result =
                EnrollmentInput.fromEnvironment(
                        Map.of(
                                "CLOUDFORGE_NODE_NAME",
                                "cloudforge-node-01",

                                "CLOUDFORGE_CONTROL_PLANE_URL",
                                "http://127.0.0.1:8080"
                        )
                );

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldLoadTokenAlongsideOtherConfiguration() {

        Optional<EnrollmentInput> result =
                EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                VALID_TOKEN,

                                "CLOUDFORGE_NODE_NAME",
                                "cloudforge-node-01"
                        )
                );

        assertTrue(result.isPresent());

        assertEquals(
                VALID_TOKEN,
                result.orElseThrow()
                        .enrollmentToken()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "malformed-token",
            "\u0000"
    })
    void shouldRejectInvalidEnvironmentToken(
            String token
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                token
                        )
                )
        );
    }

    @Test
    void shouldRejectExplicitNullEnvironmentToken() {

        Map<String, String> environment =
                new HashMap<>();

        environment.put(
                TOKEN_VARIABLE,
                null
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        environment
                )
        );
    }

    @Test
    void shouldRejectNullEnvironmentMap() {

        assertThrows(
                NullPointerException.class,

                () -> EnrollmentInput.fromEnvironment(
                        null
                )
        );
    }

    // ==========================================
    // Exact secret handling
    // ==========================================

    @Test
    void shouldNotTrimLeadingWhitespace() {

        String token =
                " " + VALID_TOKEN;

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                token
                        )
                )
        );
    }

    @Test
    void shouldNotTrimTrailingWhitespace() {

        String token =
                VALID_TOKEN + " ";

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                token
                        )
                )
        );
    }

    @Test
    void shouldRejectPaddedToken() {

        assertThrows(
                IllegalArgumentException.class,

                () -> new EnrollmentInput(
                        VALID_TOKEN + "="
                )
        );
    }

    @Test
    void shouldRejectNoncanonicalEnvironmentToken() {

        String token =
                "A".repeat(42) + "B";

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        Map.of(
                                TOKEN_VARIABLE,
                                token
                        )
                )
        );
    }

    // ==========================================
    // Secret redaction
    // ==========================================

    @Test
    void shouldRedactTokenInStringRepresentation() {

        EnrollmentInput input =
                new EnrollmentInput(VALID_TOKEN);

        assertEquals(
                "EnrollmentInput[enrollmentToken=REDACTED]",
                input.toString()
        );

        assertFalse(
                input.toString()
                        .contains(VALID_TOKEN)
        );
    }

    @Test
    void shouldRedactDifferentTokenValues() {

        EnrollmentInput first =
                new EnrollmentInput(VALID_TOKEN);

        EnrollmentInput second =
                new EnrollmentInput(ALTERNATIVE_TOKEN);

        assertEquals(
                first.toString(),
                second.toString()
        );

        assertFalse(
                second.toString()
                        .contains(ALTERNATIVE_TOKEN)
        );
    }

    @Test
    void shouldRedactTokenWhenWrappedInOptional() {

        Optional<EnrollmentInput> result =
                Optional.of(
                        new EnrollmentInput(VALID_TOKEN)
                );

        assertFalse(
                result.toString()
                        .contains(VALID_TOKEN)
        );

        assertTrue(
                result.toString()
                        .contains("REDACTED")
        );
    }

    @Test
    void shouldNotExposeInvalidTokenInException() {

        String fictionalToken =
                "fictional-sensitive-enrollment-value";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> new EnrollmentInput(
                                fictionalToken
                        )
                );

        assertEquals(
                "Invalid CloudForge secret format",
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage()
                        .contains(fictionalToken)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeInvalidEnvironmentToken() {

        String fictionalToken =
                "fictional-private-environment-token";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> EnrollmentInput.fromEnvironment(
                                Map.of(
                                        TOKEN_VARIABLE,
                                        fictionalToken
                                )
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains(fictionalToken)
        );

        assertNull(exception.getCause());
    }

    // ==========================================
    // Input immutability
    // ==========================================

    @Test
    void shouldNotChangeWhenEnvironmentMapChanges() {

        Map<String, String> environment =
                new HashMap<>();

        environment.put(
                TOKEN_VARIABLE,
                VALID_TOKEN
        );

        EnrollmentInput input =
                EnrollmentInput.fromEnvironment(
                        environment
                ).orElseThrow();

        environment.put(
                TOKEN_VARIABLE,
                ALTERNATIVE_TOKEN
        );

        assertEquals(
                VALID_TOKEN,
                input.enrollmentToken()
        );
    }

    @Test
    void shouldRemainAvailableWhenSourceMapIsCleared() {

        Map<String, String> environment =
                new HashMap<>();

        environment.put(
                TOKEN_VARIABLE,
                VALID_TOKEN
        );

        EnrollmentInput input =
                EnrollmentInput.fromEnvironment(
                        environment
                ).orElseThrow();

        environment.clear();

        assertEquals(
                VALID_TOKEN,
                input.enrollmentToken()
        );
    }

    // ==========================================
    // Separation from ordinary configuration
    // ==========================================

    @Test
    void shouldKeepEnrollmentTokenSeparateFromAgentConfig() {

        Map<String, String> environment =
                Map.of(
                        TOKEN_VARIABLE,
                        VALID_TOKEN,

                        "CLOUDFORGE_NODE_NAME",
                        "cloudforge-node-01"
                );

        AgentConfig config =
                AgentConfig.fromEnvironment(
                        environment
                );

        EnrollmentInput input =
                EnrollmentInput.fromEnvironment(
                        environment
                ).orElseThrow();

        assertEquals(
                "cloudforge-node-01",
                config.nodeName()
        );

        assertEquals(
                VALID_TOKEN,
                input.enrollmentToken()
        );

        assertFalse(
                config.toString()
                        .contains(VALID_TOKEN)
        );

        assertFalse(
                input.toString()
                        .contains(VALID_TOKEN)
        );
    }

    @Test
    void shouldLoadOrdinaryConfigWithoutEnrollmentToken() {

        Map<String, String> environment =
                Map.of();

        AgentConfig config =
                AgentConfig.fromEnvironment(
                        environment
                );

        Optional<EnrollmentInput> input =
                EnrollmentInput.fromEnvironment(
                        environment
                );

        assertNotNull(config);

        assertTrue(input.isEmpty());
    }

    @Test
    void shouldNotValidateEnrollmentTokenAsOrdinaryConfig() {

        Map<String, String> environment =
                Map.of(
                        TOKEN_VARIABLE,
                        "invalid-enrollment-token"
                );

        assertDoesNotThrow(
                () -> AgentConfig.fromEnvironment(
                        environment
                )
        );

        assertThrows(
                IllegalArgumentException.class,

                () -> EnrollmentInput.fromEnvironment(
                        environment
                )
        );
    }
}