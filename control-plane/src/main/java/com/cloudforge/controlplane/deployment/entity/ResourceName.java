package com.cloudforge.controlplane.deployment.entity;

import java.util.regex.Pattern;

/**
 * Naming rule shared by projects and applications.
 *
 * Accepts lowercase letters, digits and inner hyphens, so a
 * name can later be used as a DNS label.
 */
public final class ResourceName {

    public static final int MAX_LENGTH = 63;

    private static final Pattern FORMAT = Pattern.compile(
            "[a-z0-9](?:[a-z0-9-]*[a-z0-9])?"
    );

    private ResourceName() {
    }

    public static boolean isValid(String name) {
        return name != null
                && name.length() <= MAX_LENGTH
                && FORMAT.matcher(name).matches();
    }

    public static String require(String name) {

        if (!isValid(name)) {
            throw new IllegalArgumentException(
                    "A name needs 1 to " + MAX_LENGTH + " lowercase"
                            + " letters, digits or inner hyphens"
            );
        }

        return name;
    }
}
