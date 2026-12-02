
package com.cloudforge.controlplane.auth.web;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class BearerCredentialExtractorTest {

    private static final String VALID_CREDENTIAL =
            "B".repeat(42) + "A";

    private BearerCredentialExtractor extractor;


    @BeforeEach
    void setUp() {

        extractor = new BearerCredentialExtractor(
                new SecretHasher()
        );
    }


    private MockHttpServletRequest requestWithHeader(
            String header
    ) {

        var request = new MockHttpServletRequest();

        if (header != null) {

            request.addHeader(
                    HttpHeaders.AUTHORIZATION,
                    header
            );
        }

        return request;
    }


    private void assertAuthenticationFailure(

            MockHttpServletRequest request,

            AuthenticationException.Reason expectedReason

    ) {

        var exception = assertThrows(
                AuthenticationException.class,
                () -> extractor.extract(request)
        );

        assertEquals(
                expectedReason,
                exception.getReason()
        );

        assertEquals(
                "Node authentication failed",
                exception.getMessage()
        );
    }


    // ==========================================
    // Valid authorization headers
    // ==========================================

    @Test
    void shouldExtractValidCredential() {

        var request = requestWithHeader(
                "Bearer " + VALID_CREDENTIAL
        );

        assertEquals(
                VALID_CREDENTIAL,
                extractor.extract(request)
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "Bearer",
            "bearer",
            "BEARER",
            "BeArEr",
            "bEaReR"
    })
    void shouldAcceptCaseInsensitiveScheme(
            String scheme
    ) {

        var request = requestWithHeader(
                scheme + " " + VALID_CREDENTIAL
        );

        assertEquals(
                VALID_CREDENTIAL,
                extractor.extract(request)
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 10})
    void shouldAcceptAsciiSpaceSeparators(
            int spaces
    ) {

        var request = requestWithHeader(
                "Bearer"
                        + " ".repeat(spaces)
                        + VALID_CREDENTIAL
        );

        assertEquals(
                VALID_CREDENTIAL,
                extractor.extract(request)
        );
    }


    @Test
    void shouldPreserveCredentialCase() {

        String credential =
                "AbCdEfGhIj".repeat(4) + "xyA";

        var request = requestWithHeader(
                "bEaReR " + credential
        );

        assertEquals(
                credential,
                extractor.extract(request)
        );
    }


    @Test
    void shouldAcceptCaseInsensitiveHeaderName() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                "authorization",
                "Bearer " + VALID_CREDENTIAL
        );

        assertEquals(
                VALID_CREDENTIAL,
                extractor.extract(request)
        );
    }


    @Test
    void shouldAcceptGeneratedCredential() {

        var generator = new SecretGenerator();

        String credential =
                generator.generateSecret();

        assertEquals(
                credential,
                extractor.extract(
                        requestWithHeader(
                                "Bearer " + credential
                        )
                )
        );
    }


    // ==========================================
    // Missing credentials
    // ==========================================

    @Test
    void shouldRejectNullRequest() {

        assertAuthenticationFailure(
                null,
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    @Test
    void shouldRejectMissingAuthorizationHeader() {

        assertAuthenticationFailure(
                new MockHttpServletRequest(),
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n"
    })
    void shouldRejectBlankAuthorizationHeader(
            String header
    ) {

        assertAuthenticationFailure(
                requestWithHeader(header),
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    // ==========================================
    // Malformed authentication schemes
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "Basic",
            "Digest",
            "Token",
            "JWT",
            "Negotiate",
            "BearerToken"
    })
    void shouldRejectUnsupportedScheme(
            String scheme
    ) {

        assertAuthenticationFailure(
                requestWithHeader(
                        scheme + " " + VALID_CREDENTIAL
                ),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "Bearer",
            "Bearer ",
            "Bearer   ",
            "bearer"
    })
    void shouldRejectBearerWithoutCredential(
            String header
    ) {

        assertAuthenticationFailure(
                requestWithHeader(header),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectMissingScheme() {

        assertAuthenticationFailure(
                requestWithHeader(VALID_CREDENTIAL),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectMissingSeparator() {

        assertAuthenticationFailure(
                requestWithHeader(
                        "Bearer" + VALID_CREDENTIAL
                ),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    // ==========================================
    // Credential format validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            1, 10, 32, 42, 44, 64, 100
    })
    void shouldRejectIncorrectCredentialLength(
            int length
    ) {

        assertAuthenticationFailure(
                requestWithHeader(
                        "Bearer " + "A".repeat(length)
                ),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    static Stream<String> invalidCredentials() {

        return Stream.of(

                "+" + "A".repeat(42),

                "/" + "A".repeat(42),

                "=" + "A".repeat(42),

                "." + "A".repeat(42),

                "@" + "A".repeat(42),

                " " + "A".repeat(42),

                "\u0000" + "A".repeat(42),

                "\u00E9" + "A".repeat(42),

                "A".repeat(43) + "=",

                "A".repeat(42) + "B",

                "A".repeat(42) + "_"
        );
    }


    @ParameterizedTest
    @MethodSource("invalidCredentials")
    void shouldRejectInvalidCredentialCharacters(
            String credential
    ) {

        assertAuthenticationFailure(
                requestWithHeader(
                        "Bearer " + credential
                ),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    // ==========================================
    // Whitespace and control characters
    // ==========================================

    static Stream<String> malformedHeaders() {

        return Stream.of(

                " Bearer " + VALID_CREDENTIAL,

                "Bearer " + VALID_CREDENTIAL + " ",

                "Bearer\t" + VALID_CREDENTIAL,

                "Bearer\n" + VALID_CREDENTIAL,

                "Bearer\r" + VALID_CREDENTIAL,

                "Bearer\u00A0" + VALID_CREDENTIAL,

                "Bearer " + VALID_CREDENTIAL + "\n",

                "Bearer " + VALID_CREDENTIAL + "\r\n",

                "Bearer " + VALID_CREDENTIAL + "\t",

                "Bearer "
                        + VALID_CREDENTIAL.substring(0, 20)
                        + " "
                        + VALID_CREDENTIAL.substring(20)
        );
    }


    @ParameterizedTest
    @MethodSource("malformedHeaders")
    void shouldRejectMalformedWhitespace(
            String header
    ) {

        assertAuthenticationFailure(
                requestWithHeader(header),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    // ==========================================
    // Multiple authorization headers
    // ==========================================

    @Test
    void shouldRejectDuplicateAuthorizationHeaders() {

        var request = requestWithHeader(
                "Bearer " + VALID_CREDENTIAL
        );

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectDifferentAuthorizationHeaders() {

        var request = requestWithHeader(
                "Bearer " + VALID_CREDENTIAL
        );

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Basic abc123"
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectDuplicateCaseInsensitiveHeaderNames() {

        var request = requestWithHeader(
                "Bearer " + VALID_CREDENTIAL
        );

        request.addHeader(
                "authorization",
                "Bearer " + VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectBlankAndValidHeaderCombination() {

        var request = requestWithHeader("");

        request.addHeader(
                HttpHeaders.AUTHORIZATION,
                "Bearer " + VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectCommaSeparatedCredentials() {

        var request = requestWithHeader(
                "Bearer " + VALID_CREDENTIAL
                        + ", Bearer " + VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    // ==========================================
    // Header length boundaries
    // ==========================================

    @Test
    void shouldAcceptMaximumHeaderLength() {

        String header =
                "Bearer"
                        + " ".repeat(207)
                        + VALID_CREDENTIAL;

        assertEquals(256, header.length());

        assertEquals(
                VALID_CREDENTIAL,
                extractor.extract(
                        requestWithHeader(header)
                )
        );
    }


    @Test
    void shouldRejectHeaderAboveMaximumLength() {

        String header =
                "Bearer"
                        + " ".repeat(208)
                        + VALID_CREDENTIAL;

        assertEquals(257, header.length());

        assertAuthenticationFailure(
                requestWithHeader(header),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectExcessivelyLargeHeader() {

        assertAuthenticationFailure(
                requestWithHeader(
                        "Bearer " + "A".repeat(10000)
                ),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    @Test
    void shouldRejectExcessivelyLargeBlankHeader() {

        assertAuthenticationFailure(
                requestWithHeader(" ".repeat(10000)),
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL
        );
    }


    // ==========================================
    // Credential source restrictions
    // ==========================================

    @Test
    void shouldNotAcceptCredentialFromQueryParameter() {

        var request = new MockHttpServletRequest();

        request.addParameter(
                "credential",
                VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    @Test
    void shouldNotAcceptAlternativeCredentialHeader() {

        var request = new MockHttpServletRequest();

        request.addHeader(
                "X-Node-Credential",
                VALID_CREDENTIAL
        );

        assertAuthenticationFailure(
                request,
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );
    }


    // ==========================================
    // Secret protection
    // ==========================================

    @Test
    void shouldNotExposeCredentialInException() {

        var request = requestWithHeader(
                "Basic " + VALID_CREDENTIAL
        );

        var exception = assertThrows(
                AuthenticationException.class,
                () -> extractor.extract(request)
        );

        assertFalse(
                exception.getMessage()
                        .contains(VALID_CREDENTIAL)
        );

        assertFalse(
                exception.toString()
                        .contains(VALID_CREDENTIAL)
        );

        assertNull(exception.getCause());
    }
}
