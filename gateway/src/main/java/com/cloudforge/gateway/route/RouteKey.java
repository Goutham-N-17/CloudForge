package com.cloudforge.gateway.route;

import java.util.regex.Pattern;

/**
 * Identity of a gateway route: one application of one project.
 *
 * <p>Names follow the rule of the Control Plane, so that a route
 * exists for every application that can be deployed and for no
 * other name.
 */
public record RouteKey(String project, String application) implements Comparable<RouteKey> {

    public static final int MAX_NAME_LENGTH = 63;

    private static final Pattern NAME = Pattern.compile(
            "[a-z0-9](?:[a-z0-9-]*[a-z0-9])?"
    );

    public RouteKey {

        if (!isValidName(project) || !isValidName(application)) {
            throw new IllegalArgumentException(
                    "A route name needs 1 to " + MAX_NAME_LENGTH
                            + " lowercase letters, digits or inner hyphens");
        }
    }

    public static boolean isValidName(String name) {
        return name != null
                && name.length() <= MAX_NAME_LENGTH
                && NAME.matcher(name).matches();
    }

    @Override
    public int compareTo(RouteKey other) {

        int byProject = project.compareTo(other.project);

        return byProject != 0 ? byProject : application.compareTo(other.application);
    }

    @Override
    public String toString() {
        return project + "/" + application;
    }
}
