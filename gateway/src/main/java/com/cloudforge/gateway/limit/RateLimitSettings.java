package com.cloudforge.gateway.limit;

import java.net.InetAddress;
import java.util.Objects;
import java.util.Set;

/**
 * The rate limit configuration of the gateway.
 *
 * @param policies       the policy of every route
 * @param maxKeys        most route and client pairs with their own bucket
 * @param trustedProxies peers whose X-Forwarded-For is read
 */
public record RateLimitSettings(RateLimitPolicies policies, int maxKeys, Set<InetAddress> trustedProxies) {

    public static final int MIN_KEYS = 100;
    public static final int MAX_KEYS = 1_000_000;
    public static final int MAX_TRUSTED_PROXIES = 64;

    public RateLimitSettings {

        Objects.requireNonNull(policies, "Rate limit policies are required");
        trustedProxies = Set.copyOf(Objects.requireNonNull(trustedProxies, "Trusted proxies are required"));

        if (maxKeys < MIN_KEYS || maxKeys > MAX_KEYS) {
            throw new IllegalArgumentException("Rate limit keys must be between " + MIN_KEYS + " and " + MAX_KEYS);
        }
        if (trustedProxies.size() > MAX_TRUSTED_PROXIES) {
            throw new IllegalArgumentException("At most " + MAX_TRUSTED_PROXIES + " trusted proxies are allowed");
        }
    }
}
