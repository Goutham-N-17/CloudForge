package com.cloudforge.gateway.proxy;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Request IDs of forwarded requests.
 *
 * A client may send its own X-Request-Id, which is kept only if it
 * is the only one and has 8 to 64 letters, digits, dots,
 * underscores, colons or hyphens, starting with a letter or digit.
 * Anything else is replaced by a new UUID. The backend receives the
 * ID and the client gets it back.
 */
public final class RequestIds {

    public static final String HEADER = "X-Request-Id";

    private static final Pattern FORMAT = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:-]{7,63}"
    );

    private RequestIds() {
    }

    /** Returns the ID to use for a request with these header values. */
    public static String accepted(List<String> values) {
        return values != null
                && values.size() == 1
                && values.get(0) != null
                && FORMAT.matcher(values.get(0)).matches()
                ? values.get(0)
                : UUID.randomUUID().toString();
    }
}
