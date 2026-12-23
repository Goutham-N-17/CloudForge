package com.cloudforge.controlplane.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request an ID, returns it in X-Request-Id and puts it
 * into the log context as requestId.
 *
 * A caller may send its own ID, which is kept only if it is the
 * only X-Request-Id header and has 8 to 64 letters, digits, dots,
 * underscores, colons or hyphens, starting with a letter or digit.
 * Anything else is replaced by a new UUID, so the ID can never
 * break a log line.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";

    public static final String MDC_KEY = "requestId";

    private static final String ATTRIBUTE =
            RequestIdFilter.class.getName() + ".requestId";

    private static final Pattern FORMAT = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:-]{7,63}"
    );

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain
    ) throws ServletException, IOException {

        String requestId = accepted(
                Collections.list(request.getHeaders(HEADER))
        );

        request.setAttribute(ATTRIBUTE, requestId);
        response.setHeader(HEADER, requestId);
        MDC.put(MDC_KEY, requestId);

        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /**
     * Returns the ID of this request, or null outside a request that
     * passed this filter.
     */
    public static String current(HttpServletRequest request) {
        return request.getAttribute(ATTRIBUTE) instanceof String id
                ? id
                : null;
    }

    /** Returns whether a value is a well-formed request ID. */
    public static boolean isValid(String value) {
        return value != null && FORMAT.matcher(value).matches();
    }

    static String accepted(List<String> values) {
        return values.size() == 1 && isValid(values.get(0))
                ? values.get(0)
                : UUID.randomUUID().toString();
    }
}
