package com.cloudforge.common.workload;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Validated container image reference.
 *
 * Accepted form:
 *
 *     [registry[:port]/]path[:tag][@sha256:digest]
 *
 * A tag or digest is mandatory so that an image never
 * silently resolves to "latest".
 *
 * The grammar cannot match whitespace, control characters,
 * shell metacharacters or a leading hyphen. A valid value
 * therefore cannot be mistaken for a command-line option.
 */
public record ImageReference(String value) {

    public static final int MAX_LENGTH = 255;

    private static final String REGISTRY_LABEL =
            "[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?";

    private static final String REGISTRY =
            REGISTRY_LABEL
                    + "(?:\\." + REGISTRY_LABEL + ")*"
                    + "(?::[0-9]{1,5})?";

    private static final String PATH_COMPONENT =
            "[a-z0-9]+(?:(?:\\.|__?|-+)[a-z0-9]+)*";

    private static final String TAG =
            "[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}";

    private static final String DIGEST =
            "sha256:[0-9a-f]{64}";

    private static final Pattern FORMAT = Pattern.compile(
            "(?:" + REGISTRY + "/)?"
                    + PATH_COMPONENT
                    + "(?:/" + PATH_COMPONENT + ")*"
                    + "(?::" + TAG + "(?:@" + DIGEST + ")?"
                    + "|@" + DIGEST + ")"
    );

    public ImageReference {

        Objects.requireNonNull(
                value,
                "Image reference is required"
        );

        // The rejected value is never echoed: it is untrusted
        // input and could carry control characters into logs.
        if (value.length() > MAX_LENGTH
                || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid container image reference"
            );
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
