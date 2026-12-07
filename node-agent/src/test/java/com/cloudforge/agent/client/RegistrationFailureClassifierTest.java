package com.cloudforge.agent.client;

import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.enrollment.RegistrationFailureReason;
import com.cloudforge.agent.enrollment.RegistrationOutcome;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLHandshakeException;

import java.io.IOException;
import java.io.EOFException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.net.http.HttpConnectTimeoutException;

import java.util.OptionalInt;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationFailureClassifierTest {

    private static void assertFailure(
            RegistrationException exception,
            RegistrationFailureReason reason,
            RegistrationOutcome outcome,
            OptionalInt status
    ) {
        assertSame(reason, exception.reason());
        assertSame(outcome, exception.outcome());
        assertEquals(status, exception.httpStatusCode());

        String expectedMessage = reason.safeMessage();

        if (status.isPresent()) {
            expectedMessage +=
                    " (HTTP " + status.getAsInt() + ")";
        }

        assertEquals(expectedMessage, exception.getMessage());
        assertNull(exception.getCause());
        assertEquals(0, exception.getSuppressed().length);
    }

    // HTTP 201 is the only accepted status.

    @Test
    void shouldAcceptHttpCreated() {

        assertDoesNotThrow(
                () -> RegistrationFailureClassifier
                        .requireCreated(201)
        );
    }

    // Explicit registration rejections.

    private static Stream<Arguments> rejectionStatuses() {

        return Stream.of(
                Arguments.of(
                        400,
                        RegistrationFailureReason.REQUEST_REJECTED
                ),
                Arguments.of(
                        401,
                        RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED
                ),
                Arguments.of(
                        409,
                        RegistrationFailureReason.NODE_NAME_CONFLICT
                )
        );
    }

    @ParameterizedTest
    @MethodSource("rejectionStatuses")
    void shouldClassifyExplicitRejection(
            int status,
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> RegistrationFailureClassifier
                                .requireCreated(status)
                );

        assertFailure(
                exception,
                reason,
                RegistrationOutcome.REJECTED,
                OptionalInt.of(status)
        );
    }

    // All 100 redirect-range status values.

    private static Stream<Integer> redirectStatuses() {

        return java.util.stream.IntStream
                .rangeClosed(300, 399)
                .boxed();
    }

    @ParameterizedTest
    @MethodSource("redirectStatuses")
    void shouldClassifyRedirectStatus(int status) {

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> RegistrationFailureClassifier
                                .requireCreated(status)
                );

        assertFailure(
                exception,
                RegistrationFailureReason.UNEXPECTED_REDIRECT,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(status)
        );
    }

    // All 100 server-error-range status values.

    private static Stream<Integer> serverErrorStatuses() {

        return java.util.stream.IntStream
                .rangeClosed(500, 599)
                .boxed();
    }

    @ParameterizedTest
    @MethodSource("serverErrorStatuses")
    void shouldClassifyServerError(int status) {

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> RegistrationFailureClassifier
                                .requireCreated(status)
                );

        assertFailure(
                exception,
                RegistrationFailureReason.SERVER_ERROR,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(status)
        );
    }

    // All remaining valid numeric HTTP status values.

    private static Stream<Integer> unexpectedStatuses() {

        return java.util.stream.IntStream
                .rangeClosed(100, 499)
                .filter(status -> status != 201)
                .filter(status -> status != 400)
                .filter(status -> status != 401)
                .filter(status -> status != 409)
                .filter(status -> status < 300 || status > 399)
                .boxed();
    }

    @ParameterizedTest
    @MethodSource("unexpectedStatuses")
    void shouldClassifyUnexpectedStatus(int status) {

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> RegistrationFailureClassifier
                                .requireCreated(status)
                );

        assertFailure(
                exception,
                RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(status)
        );
    }

    // Invalid numeric HTTP status values.

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1000,
            -1,
            0,
            1,
            50,
            99,
            600,
            601,
            999,
            1000,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidStatus(int status) {

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> RegistrationFailureClassifier
                                .requireCreated(status)
                );

        assertFailure(
                exception,
                RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );
    }

    // Timeout failures and subclasses.

    private static Stream<IOException> timeoutFailures() {

        return Stream.of(
                new HttpTimeoutException("fictional-secret"),
                new HttpConnectTimeoutException("fictional-secret"),
                new HttpTimeoutException(null)
        );
    }

    @ParameterizedTest
    @MethodSource("timeoutFailures")
    void shouldClassifyTimeout(IOException failure) {

        RegistrationException exception =
                RegistrationFailureClassifier
                        .transportFailure(failure);

        assertFailure(
                exception,
                RegistrationFailureReason.EXECUTION_TIMEOUT,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );

        assertFalse(
                exception.toString().contains("fictional-secret")
        );
    }

    // General transport failures.

    private static Stream<IOException> transportFailures() {

        return Stream.of(
                new IOException("fictional-secret"),
                new ConnectException("fictional-secret"),
                new UnknownHostException("fictional-secret"),
                new SocketException("fictional-secret"),
                new EOFException("fictional-secret"),
                new SSLHandshakeException("fictional-secret"),
                new IOException()
        );
    }

    @ParameterizedTest
    @MethodSource("transportFailures")
    void shouldClassifyGeneralTransportFailure(
            IOException failure
    ) {

        RegistrationException exception =
                RegistrationFailureClassifier
                        .transportFailure(failure);

        assertFailure(
                exception,
                RegistrationFailureReason.TRANSPORT_FAILURE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );

        assertFalse(
                exception.toString().contains("fictional-secret")
        );
    }

    @Test
    void shouldRejectNullTransportFailure() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> RegistrationFailureClassifier
                                .transportFailure(null)
                );

        assertEquals(
                "Transport failure is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldNotExposeNestedTransportCause() {

        IOException failure = new IOException(
                "fictional-sensitive-message",
                new IOException("fictional-sensitive-cause")
        );

        RegistrationException exception =
                RegistrationFailureClassifier
                        .transportFailure(failure);

        assertFailure(
                exception,
                RegistrationFailureReason.TRANSPORT_FAILURE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );

        assertFalse(
                exception.toString().contains("fictional-sensitive")
        );
    }

    // Local preparation failure.

    @Test
    void shouldClassifyRequestPreparationFailure() {

        assertFailure(
                RegistrationFailureClassifier
                        .requestPreparationFailed(),
                RegistrationFailureReason.REQUEST_PREPARATION_FAILED,
                RegistrationOutcome.NOT_SUBMITTED,
                OptionalInt.empty()
        );
    }

    // Invalid successful registration responses.

    @Test
    void shouldClassifyInvalidContentType() {

        assertFailure(
                RegistrationFailureClassifier.invalidContentType(),
                RegistrationFailureReason.INVALID_CONTENT_TYPE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldClassifyInvalidResponse() {

        assertFailure(
                RegistrationFailureClassifier.invalidResponse(),
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldClassifyNodeNameMismatch() {

        assertFailure(
                RegistrationFailureClassifier.nodeNameMismatch(),
                RegistrationFailureReason.NODE_NAME_MISMATCH,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldReturnIndependentExceptionInstances() {

        RegistrationException first =
                RegistrationFailureClassifier.invalidResponse();

        RegistrationException second =
                RegistrationFailureClassifier.invalidResponse();

        assertNotSame(first, second);
        assertEquals(first.reason(), second.reason());
        assertEquals(first.outcome(), second.outcome());
        assertEquals(first.getMessage(), second.getMessage());
    }
}