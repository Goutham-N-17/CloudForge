package com.cloudforge.broker.model;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Name of a topic, a consumer group or a client.
 *
 * <p>A name has 1 to 63 characters: lowercase letters, digits,
 * dots, underscores and hyphens, and it starts with a letter. Two
 * dots in a row are not accepted. Slashes, backslashes and every
 * other character are rejected, so a name can never be read as a
 * path. The broker still never uses a name in a file path: files
 * are named after internal identifiers.
 */
public record ResourceName(String value) implements Comparable<ResourceName> {

    public static final int MAX_LENGTH = 63;

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9._-]{0,62}");

    public ResourceName {

        Objects.requireNonNull(value, "Name is required");

        if (!isValid(value)) {
            throw new IllegalArgumentException("Invalid name");
        }
    }

    /** Whether the text is a valid name. */
    public static boolean isValid(String value) {
        return value != null
                && NAME.matcher(value).matches()
                && !value.contains("..");
    }

    /** The name, or none when the text is not a valid name. */
    public static Optional<ResourceName> parse(String value) {
        return isValid(value) ? Optional.of(new ResourceName(value)) : Optional.empty();
    }

    @Override
    public int compareTo(ResourceName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
