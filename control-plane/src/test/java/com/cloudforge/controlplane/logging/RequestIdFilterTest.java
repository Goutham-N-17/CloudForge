package com.cloudforge.controlplane.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @ParameterizedTest
    @ValueSource(strings = {
            "abcdefgh",
            "0f8e9a3c-1d2b-4c5d-8e7f-001122334455",
            "trace:01.02_03-04"
    })
    void shouldKeepAWellFormedId(String id) {
        assertThat(RequestIdFilter.accepted(List.of(id))).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "short",
            "-starts-with-hyphen",
            "has space inside",
            "line\r\nbreak-12345",
            "tab\tinside-12345",
            "quote\"inside-1234",
            "{json:inside}-123"
    })
    void shouldReplaceAMalformedId(String id) {
        assertUuid(RequestIdFilter.accepted(List.of(id)));
    }

    @Test
    void shouldReplaceATooLongMissingOrRepeatedId() {
        assertUuid(RequestIdFilter.accepted(List.of("a".repeat(65))));
        assertThat(RequestIdFilter.accepted(List.of("a".repeat(64))))
                .isEqualTo("a".repeat(64));
        assertUuid(RequestIdFilter.accepted(List.of()));
        assertUuid(RequestIdFilter.accepted(
                List.of("abcdefgh", "abcdefgh")
        ));
    }

    @Test
    void shouldReturnTheIdAndKeepItInTheLogContextDuringTheRequest()
            throws Exception {

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> logged = new AtomicReference<>();
        request.addHeader(RequestIdFilter.HEADER, "client-request-1");

        filter.doFilter(request, response, (req, res) ->
                logged.set(MDC.get(RequestIdFilter.MDC_KEY)));

        assertThat(response.getHeader(RequestIdFilter.HEADER))
                .isEqualTo("client-request-1");
        assertThat(logged.get()).isEqualTo("client-request-1");
        assertThat(RequestIdFilter.current(request))
                .isEqualTo("client-request-1");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void shouldClearTheLogContextWhenTheRequestFails() {

        MockHttpServletRequest request = new MockHttpServletRequest();

        try {
            filter.doFilter(request, new MockHttpServletResponse(),
                    (req, res) -> {
                        throw new IllegalStateException("failed");
                    });
        } catch (Exception expected) {
            assertThat(expected).isInstanceOf(IllegalStateException.class);
        }

        assertUuid(RequestIdFilter.current(request));
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    private static void assertUuid(String value) {
        assertThat(UUID.fromString(value).toString()).isEqualTo(value);
    }
}
