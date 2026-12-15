package com.cloudforge.gateway.route;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Maps a request target to a route.
 *
 * <p>Application traffic uses the prefix /apps/{project}/{application}.
 * The rest of the raw path and the raw query are passed on unchanged,
 * without decoding. Absolute-form targets and dot segments are
 * rejected, so that a client can neither name another destination nor
 * step out of the path it addressed.
 */
public final class RouteParser {

    public static final String PREFIX = "/apps/";

    private static final Set<String> DOT_SEGMENTS = Set.of(
            ".", "..", "%2e", "%2e%2e", ".%2e", "%2e."
    );

    private RouteParser() {
    }

    public sealed interface Result permits Routed, NotRouted, Invalid {
    }

    /** The target names a route. */
    public record Routed(RoutedRequest request) implements Result {
    }

    /** The target names no route, or a name no route can have. */
    public record NotRouted() implements Result {
    }

    /** The target is malformed or unsafe. */
    public record Invalid(String reason) implements Result {
    }

    public static Result parse(URI target) {

        if (target == null) {
            return new Invalid("A request target is required");
        }

        if (target.isAbsolute() || target.getRawAuthority() != null) {
            return new Invalid("Only origin-form request targets are accepted");
        }

        String rawPath = target.getRawPath();

        if (rawPath == null || !rawPath.startsWith("/")) {
            return new Invalid("The request path must start with a slash");
        }

        if (!rawPath.startsWith(PREFIX)) {
            return new NotRouted();
        }

        String rest = rawPath.substring(PREFIX.length());

        int projectEnd = rest.indexOf('/');

        if (projectEnd < 0) {
            return new NotRouted();
        }

        String project = rest.substring(0, projectEnd);
        String afterProject = rest.substring(projectEnd + 1);

        int applicationEnd = afterProject.indexOf('/');

        String application = applicationEnd < 0
                ? afterProject
                : afterProject.substring(0, applicationEnd);

        String upstreamPath = applicationEnd < 0
                ? "/"
                : afterProject.substring(applicationEnd);

        if (!RouteKey.isValidName(project) || !RouteKey.isValidName(application)) {
            return new NotRouted();
        }

        if (containsDotSegment(upstreamPath)) {
            return new Invalid("Dot segments are not accepted in the request path");
        }

        return new Routed(new RoutedRequest(
                new RouteKey(project, application),
                upstreamPath,
                target.getRawQuery()
        ));
    }

    private static boolean containsDotSegment(String rawPath) {

        for (String segment : rawPath.split("/", -1)) {

            if (DOT_SEGMENTS.contains(segment.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }

        return false;
    }
}
