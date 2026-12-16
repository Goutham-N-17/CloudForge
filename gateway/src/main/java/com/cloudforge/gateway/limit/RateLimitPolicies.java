package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.route.RouteKey;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The rate limit of every route: a default, and overrides for single
 * routes. An override wins over the default. A route without a policy
 * is not limited.
 *
 * <p>Policies are read once at start; a change needs a restart.
 */
public record RateLimitPolicies(
        Optional<RateLimitPolicy> defaultPolicy,
        Map<RouteKey, Optional<RateLimitPolicy>> overrides
) {

    public static final RateLimitPolicies DISABLED = new RateLimitPolicies(Optional.empty(), Map.of());

    private static final String OFF = "off";

    public RateLimitPolicies {
        Objects.requireNonNull(defaultPolicy, "Default policy is required");
        overrides = Map.copyOf(Objects.requireNonNull(overrides, "Overrides are required"));
    }

    /** The policy of a route, empty when the route is not limited. */
    public Optional<RateLimitPolicy> forRoute(RouteKey route) {
        return overrides.getOrDefault(route, defaultPolicy);
    }

    /**
     * Reads overrides written as {@code project/application=capacity:perSecond}
     * or {@code project/application=off}, separated by commas.
     *
     * @throws IllegalArgumentException for any malformed entry, with a
     *                                  message that repeats no value
     */
    public static Map<RouteKey, Optional<RateLimitPolicy>> parseOverrides(String text) {

        Map<RouteKey, Optional<RateLimitPolicy>> overrides = new HashMap<>();

        if (text == null || text.isBlank()) {
            return overrides;
        }

        for (String entry : text.split(",", -1)) {

            String[] parts = entry.trim().split("=", -1);

            if (parts.length != 2) {
                throw invalid();
            }

            RouteKey route = route(parts[0].trim());
            Optional<RateLimitPolicy> policy = policy(parts[1].trim());

            if (overrides.put(route, policy) != null) {
                throw new IllegalArgumentException("A route has more than one rate limit");
            }
        }

        return overrides;
    }

    private static RouteKey route(String text) {

        String[] names = text.split("/", -1);

        if (names.length != 2 || !RouteKey.isValidName(names[0]) || !RouteKey.isValidName(names[1])) {
            throw invalid();
        }

        return new RouteKey(names[0], names[1]);
    }

    private static Optional<RateLimitPolicy> policy(String text) {

        if (OFF.equals(text.toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }

        String[] numbers = text.split(":", -1);

        if (numbers.length != 2 || !numbers[0].matches("\\d{1,7}") || !numbers[1].matches("\\d{1,7}")) {
            throw invalid();
        }

        try {
            return Optional.of(RateLimitPolicy.perSecond(
                    Integer.parseInt(numbers[0]), Integer.parseInt(numbers[1])));
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(
                "Route rate limits must be project/application=capacity:perSecond or project/application=off");
    }
}
