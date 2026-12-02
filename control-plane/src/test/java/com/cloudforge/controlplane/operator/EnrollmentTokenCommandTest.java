
package com.cloudforge.controlplane.operator;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import java.nio.charset.StandardCharsets;

import java.time.Duration;
import java.time.Instant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class EnrollmentTokenCommandTest {

    private static final String COMMAND =
            "--cloudforge.operator.command=issue-enrollment-token";

    private static final String NON_WEB_MODE =
            "--spring.main.web-application-type=none";

    private static final String LIFETIME =
            "--cloudforge.operator.lifetime-minutes=";

    private static final String DESCRIPTION =
            "--cloudforge.operator.description=";

    private static final String RAW_TOKEN =
            "A".repeat(43);

    private static final UUID TOKEN_ID =
            UUID.fromString(
                    "11111111-2222-3333-4444-555555555555"
            );

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-02T04:30:00Z");


    private EnrollmentTokenService tokenService;

    private MockEnvironment environment;

    private EnrollmentTokenCommand command;

    private ByteArrayOutputStream buffer;

    private PrintStream output;


    @BeforeEach
    void setUp() {

        tokenService = mock(
                EnrollmentTokenService.class
        );

        environment = new MockEnvironment()
                .withProperty(
                        "spring.main.web-application-type",
                        "none"
                );

        command = new EnrollmentTokenCommand(
                tokenService,
                environment
        );

        buffer = new ByteArrayOutputStream();

        output = new PrintStream(
                buffer,
                true,
                StandardCharsets.UTF_8
        );
    }


    private IssuedEnrollmentToken issuedToken(
            long minutes
    ) {

        return new IssuedEnrollmentToken(
                TOKEN_ID,
                RAW_TOKEN,
                CREATED_AT,
                CREATED_AT.plus(
                        Duration.ofMinutes(minutes)
                )
        );
    }


    private DefaultApplicationArguments validArguments(
            String... additionalArguments
    ) {

        List<String> arguments = new ArrayList<>();

        arguments.add(COMMAND);

        arguments.add(NON_WEB_MODE);

        arguments.addAll(
                Arrays.asList(additionalArguments)
        );

        return new DefaultApplicationArguments(
                arguments.toArray(String[]::new)
        );
    }


    private String capturedOutput() {

        return buffer.toString(
                StandardCharsets.UTF_8
        );
    }


    private void assertRejected(
            DefaultApplicationArguments arguments
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> command.execute(
                        arguments,
                        output
                )
        );

        verifyNoInteractions(tokenService);

        assertTrue(
                capturedOutput().isEmpty()
        );
    }


    // Successful command execution

    @Test
    void shouldIssueTokenWithDefaultOptions() {

        when(tokenService.issueToken(null, null))
                .thenReturn(issuedToken(15));

        command.execute(
                validArguments(),
                output
        );

        verify(tokenService)
                .issueToken(null, null);

        verifyNoMoreInteractions(tokenService);

        assertTrue(
                capturedOutput().contains(
                        "CLOUDFORGE ENROLLMENT TOKEN ISSUED"
                )
        );
    }


    @Test
    void shouldIssueTokenWithDescription() {

        String description =
                "Local worker enrollment";

        when(tokenService.issueToken(
                description,
                null
        )).thenReturn(issuedToken(15));

        command.execute(
                validArguments(
                        DESCRIPTION + description
                ),
                output
        );

        verify(tokenService)
                .issueToken(
                        description,
                        null
                );

        assertTrue(
                capturedOutput().contains(
                        "Enrollment token: " + RAW_TOKEN
                )
        );
    }


    @Test
    void shouldIssueTokenWithCustomLifetime() {

        Duration lifetime =
                Duration.ofMinutes(30);

        when(tokenService.issueToken(
                null,
                lifetime
        )).thenReturn(issuedToken(30));

        command.execute(
                validArguments(
                        LIFETIME + "30"
                ),
                output
        );

        verify(tokenService)
                .issueToken(
                        null,
                        lifetime
                );
    }


    @Test
    void shouldAcceptDescriptionAndLifetimeTogether() {

        String description =
                "Worker bootstrap";

        Duration lifetime =
                Duration.ofMinutes(10);

        when(tokenService.issueToken(
                description,
                lifetime
        )).thenReturn(issuedToken(10));

        command.execute(
                validArguments(
                        DESCRIPTION + description,
                        LIFETIME + "10"
                ),
                output
        );

        verify(tokenService)
                .issueToken(
                        description,
                        lifetime
                );
    }


    @Test
    void shouldPrintTokenMetadataAndSecretOnce() {

        when(tokenService.issueToken(null, null))
                .thenReturn(issuedToken(15));

        command.execute(
                validArguments(),
                output
        );

        String text = capturedOutput();

        assertTrue(text.contains(
                "Token ID: " + TOKEN_ID
        ));

        assertTrue(text.contains(
                "Created at: " + CREATED_AT
        ));

        assertTrue(text.contains(
                "Expires at: "
                        + CREATED_AT.plusSeconds(900)
        ));

        assertTrue(text.contains(
                "Enrollment token: " + RAW_TOKEN
        ));

        assertTrue(text.contains(
                "Store this token securely."
        ));

        assertTrue(text.contains(
                "It will not be displayed again."
        ));

        assertEquals(
                text.indexOf(RAW_TOKEN),
                text.lastIndexOf(RAW_TOKEN)
        );
    }


    // Application mode restrictions

    @ParameterizedTest
    @ValueSource(strings = {
            "servlet",
            "reactive"
    })
    void shouldRejectWebApplicationMode(
            String mode
    ) {

        environment.setProperty(
                "spring.main.web-application-type",
                mode
        );

        assertRejected(
                validArguments()
        );
    }


    @Test
    void shouldRejectMissingEnvironmentMode() {

        command = new EnrollmentTokenCommand(
                tokenService,
                new MockEnvironment()
        );

        assertRejected(
                validArguments()
        );
    }


    @Test
    void shouldRequireExplicitNonWebArgument() {

        assertRejected(
                new DefaultApplicationArguments(
                        COMMAND
                )
        );
    }


    @Test
    void shouldRejectExplicitServletArgument() {

        assertRejected(
                new DefaultApplicationArguments(
                        COMMAND,
                        "--spring.main.web-application-type=servlet"
                )
        );
    }


    // Operator argument validation

    @Test
    void shouldRejectMissingExplicitCommand() {

        assertRejected(
                new DefaultApplicationArguments(
                        NON_WEB_MODE
                )
        );
    }


    @Test
    void shouldRejectUnknownCommand() {

        assertRejected(
                new DefaultApplicationArguments(
                        NON_WEB_MODE,
                        "--cloudforge.operator.command=unknown"
                )
        );
    }


    @Test
    void shouldRejectUnexpectedOption() {

        assertRejected(
                validArguments(
                        "--unexpected-option=true"
                )
        );
    }


    @Test
    void shouldRejectPositionalArgument() {

        assertRejected(
                validArguments(
                        "unexpected-position"
                )
        );
    }


    @Test
    void shouldRejectDuplicateCommandOption() {

        assertRejected(
                validArguments(COMMAND)
        );
    }


    @Test
    void shouldRejectDuplicateDescription() {

        assertRejected(
                validArguments(
                        DESCRIPTION + "first",
                        DESCRIPTION + "second"
                )
        );
    }


    @Test
    void shouldRejectBlankDescription() {

        assertRejected(
                validArguments(
                        DESCRIPTION + "   "
                )
        );
    }


    @Test
    void shouldRejectDescriptionWithoutValue() {

        assertRejected(
                validArguments(
                        "--cloudforge.operator.description"
                )
        );
    }


    // Lifetime validation

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "61",
            "abc",
            "1.5",
            "9223372036854775808",
            ""
    })
    void shouldRejectInvalidLifetime(
            String value
    ) {

        assertRejected(
                validArguments(
                        LIFETIME + value
                )
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {
            1,
            60
    })
    void shouldAcceptLifetimeBoundary(
            int minutes
    ) {

        Duration lifetime =
                Duration.ofMinutes(minutes);

        when(tokenService.issueToken(
                null,
                lifetime
        )).thenReturn(
                issuedToken(minutes)
        );

        command.execute(
                validArguments(
                        LIFETIME + minutes
                ),
                output
        );

        verify(tokenService)
                .issueToken(
                        null,
                        lifetime
                );
    }


    // Constructor and execution safeguards

    @Test
    void shouldRejectNullTokenService() {

        assertThrows(
                NullPointerException.class,
                () -> new EnrollmentTokenCommand(
                        null,
                        environment
                )
        );
    }


    @Test
    void shouldRejectNullEnvironment() {

        assertThrows(
                NullPointerException.class,
                () -> new EnrollmentTokenCommand(
                        tokenService,
                        null
                )
        );
    }


    @Test
    void shouldRejectNullArguments() {

        assertThrows(
                NullPointerException.class,
                () -> command.execute(
                        null,
                        output
                )
        );

        verifyNoInteractions(tokenService);
    }


    @Test
    void shouldRejectNullOutputStream() {

        assertThrows(
                NullPointerException.class,
                () -> command.execute(
                        validArguments(),
                        null
                )
        );

        verifyNoInteractions(tokenService);
    }


    // Service failure handling

    @Test
    void shouldNotPrintSuccessWhenTokenServiceFails() {

        when(tokenService.issueToken(null, null))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated service failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> command.execute(
                        validArguments(),
                        output
                )
        );

        verify(tokenService)
                .issueToken(null, null);

        assertTrue(
                capturedOutput().isEmpty()
        );
    }
}
