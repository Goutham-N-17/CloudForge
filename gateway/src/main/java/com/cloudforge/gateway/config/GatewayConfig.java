package com.cloudforge.gateway.config;

import com.cloudforge.gateway.balance.BalancingMode;
import com.cloudforge.gateway.health.HealthPolicy;
import com.cloudforge.gateway.limit.ClientIdentity;
import com.cloudforge.gateway.limit.RateLimitPolicies;
import com.cloudforge.gateway.limit.RateLimitPolicy;
import com.cloudforge.gateway.limit.RateLimitSettings;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validated configuration of the gateway process.
 *
 * <p>Values come from environment variables. Every value has a
 * safe default, and an invalid value stops the gateway before it
 * accepts a connection.
 */
public record GatewayConfig(
        InetSocketAddress listenAddress,
        URI controlPlaneUrl,
        Duration upstreamConnectTimeout,
        Duration upstreamRequestTimeout,
        int maxRequestBodyBytes,
        int maxConcurrentRequests,
        String gatewayToken,
        Duration routePollInterval,
        BalancingMode balancing,
        HealthPolicy health,
        RateLimitSettings rateLimit
) {

    public static final String HOST = "CLOUDFORGE_GATEWAY_HOST";
    public static final String PORT = "CLOUDFORGE_GATEWAY_PORT";
    public static final String CONTROL_PLANE_URL = "CLOUDFORGE_CONTROL_PLANE_URL";
    public static final String CONNECT_TIMEOUT_MS = "CLOUDFORGE_GATEWAY_CONNECT_TIMEOUT_MS";
    public static final String REQUEST_TIMEOUT_MS = "CLOUDFORGE_GATEWAY_REQUEST_TIMEOUT_MS";
    public static final String MAX_BODY_BYTES = "CLOUDFORGE_GATEWAY_MAX_BODY_BYTES";
    public static final String MAX_CONCURRENT_REQUESTS = "CLOUDFORGE_GATEWAY_MAX_CONCURRENT_REQUESTS";
    public static final String GATEWAY_TOKEN = "CLOUDFORGE_GATEWAY_TOKEN";
    public static final String ROUTE_POLL_MS = "CLOUDFORGE_GATEWAY_ROUTE_POLL_MS";
    public static final String BALANCING = "CLOUDFORGE_GATEWAY_BALANCING";
    public static final String HEALTH_INTERVAL_MS = "CLOUDFORGE_GATEWAY_HEALTH_INTERVAL_MS";
    public static final String HEALTH_TIMEOUT_MS = "CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS";
    public static final String HEALTH_FAILURES = "CLOUDFORGE_GATEWAY_HEALTH_FAILURES";
    public static final String HEALTH_SUCCESSES = "CLOUDFORGE_GATEWAY_HEALTH_SUCCESSES";
    public static final String RATE_CAPACITY = "CLOUDFORGE_GATEWAY_RATE_CAPACITY";
    public static final String RATE_PER_SECOND = "CLOUDFORGE_GATEWAY_RATE_PER_SECOND";
    public static final String RATE_ROUTES = "CLOUDFORGE_GATEWAY_RATE_ROUTES";
    public static final String RATE_MAX_KEYS = "CLOUDFORGE_GATEWAY_RATE_MAX_KEYS";
    public static final String TRUSTED_PROXIES = "CLOUDFORGE_GATEWAY_TRUSTED_PROXIES";

    /** 100 requests at once and 50 a second per route and client, 10,000 keys, no trusted proxy. */
    public static final RateLimitSettings DEFAULT_RATE_LIMIT = new RateLimitSettings(
            new RateLimitPolicies(Optional.of(RateLimitPolicy.perSecond(100, 50)), Map.of()), 10_000, Set.of());

    /** One probe a second, 500 ms to answer, down after 3 failures, up after 2 successes. */
    public static final HealthPolicy DEFAULT_HEALTH =
            new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 3, 2);

    static final String DEFAULT_HOST = "127.0.0.1";
    static final int DEFAULT_PORT = 8090;
    static final String DEFAULT_CONTROL_PLANE_URL = "http://127.0.0.1:8080";
    static final int DEFAULT_CONNECT_TIMEOUT_MS = 1_000;
    static final int DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
    static final int DEFAULT_MAX_BODY_BYTES = 1_048_576;
    static final int DEFAULT_MAX_CONCURRENT_REQUESTS = 64;
    static final int DEFAULT_ROUTE_POLL_MS = 2_000;

    static final int MIN_TIMEOUT_MS = 100;
    static final int MAX_CONNECT_TIMEOUT_MS = 60_000;
    static final int MAX_REQUEST_TIMEOUT_MS = 300_000;
    static final int MAX_BODY_LIMIT = 16_777_216;
    static final int MAX_CONCURRENCY_LIMIT = 1_024;
    static final int MIN_ROUTE_POLL_MS = 200;
    static final int MAX_ROUTE_POLL_MS = 60_000;
    static final int MAX_TOKEN_LENGTH = 512;
    static final int MIN_HEALTH_INTERVAL_MS = 100;
    static final int MAX_HEALTH_INTERVAL_MS = 60_000;
    static final int MIN_HEALTH_TIMEOUT_MS = 50;

    private static final Pattern IPV4 = Pattern.compile(
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}"
    );

    private static final Pattern DIGITS = Pattern.compile("\\d{1,9}");

    public GatewayConfig {

        Objects.requireNonNull(listenAddress, "Listen address is required");
        Objects.requireNonNull(controlPlaneUrl, "Control Plane URL is required");
        Objects.requireNonNull(upstreamConnectTimeout, "Connect timeout is required");
        Objects.requireNonNull(upstreamRequestTimeout, "Request timeout is required");
        Objects.requireNonNull(gatewayToken, "Gateway token is required, empty when absent");
        Objects.requireNonNull(routePollInterval, "Route poll interval is required");
        Objects.requireNonNull(balancing, "Balancing mode is required");
        Objects.requireNonNull(health, "Health policy is required");
        Objects.requireNonNull(rateLimit, "Rate limit settings are required");

        if (listenAddress.isUnresolved()
                || !listenAddress.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException(
                    "The gateway listens on a loopback address only");
        }

        requireBetween("Connect timeout",
                upstreamConnectTimeout.toMillis(), MIN_TIMEOUT_MS, MAX_CONNECT_TIMEOUT_MS);
        requireBetween("Request timeout",
                upstreamRequestTimeout.toMillis(), MIN_TIMEOUT_MS, MAX_REQUEST_TIMEOUT_MS);
        requireBetween("Maximum request body", maxRequestBodyBytes, 0, MAX_BODY_LIMIT);
        requireBetween("Maximum concurrent requests",
                maxConcurrentRequests, 1, MAX_CONCURRENCY_LIMIT);
        requireBetween("Route poll interval",
                routePollInterval.toMillis(), MIN_ROUTE_POLL_MS, MAX_ROUTE_POLL_MS);
        requireToken(gatewayToken);
    }

    /** Whether a gateway token for the route API is configured. */
    public boolean hasGatewayToken() {
        return !gatewayToken.isEmpty();
    }

    /** Never prints the gateway token. */
    @Override
    public String toString() {
        return "GatewayConfig[listenAddress=" + listenAddress
                + ", controlPlaneUrl=" + controlPlaneUrl
                + ", upstreamConnectTimeout=" + upstreamConnectTimeout
                + ", upstreamRequestTimeout=" + upstreamRequestTimeout
                + ", maxRequestBodyBytes=" + maxRequestBodyBytes
                + ", maxConcurrentRequests=" + maxConcurrentRequests
                + ", gatewayToken=" + (hasGatewayToken() ? "<set>" : "<none>")
                + ", routePollInterval=" + routePollInterval
                + ", balancing=" + balancing.configName()
                + ", health=" + health
                + ", rateLimit=" + rateLimit + "]";
    }

    public static GatewayConfig fromEnvironment() {
        return fromEnvironment(System.getenv());
    }

    public static GatewayConfig fromEnvironment(Map<String, String> environment) {

        Objects.requireNonNull(environment, "Environment is required");

        InetAddress host = parseLoopbackHost(
                environment.getOrDefault(HOST, DEFAULT_HOST));

        int port = parseInteger(environment, PORT, DEFAULT_PORT, 1, 65_535);

        return new GatewayConfig(
                new InetSocketAddress(host, port),
                parseControlPlaneUrl(
                        environment.getOrDefault(CONTROL_PLANE_URL, DEFAULT_CONTROL_PLANE_URL)),
                Duration.ofMillis(parseInteger(environment, CONNECT_TIMEOUT_MS,
                        DEFAULT_CONNECT_TIMEOUT_MS, MIN_TIMEOUT_MS, MAX_CONNECT_TIMEOUT_MS)),
                Duration.ofMillis(parseInteger(environment, REQUEST_TIMEOUT_MS,
                        DEFAULT_REQUEST_TIMEOUT_MS, MIN_TIMEOUT_MS, MAX_REQUEST_TIMEOUT_MS)),
                parseInteger(environment, MAX_BODY_BYTES,
                        DEFAULT_MAX_BODY_BYTES, 0, MAX_BODY_LIMIT),
                parseInteger(environment, MAX_CONCURRENT_REQUESTS,
                        DEFAULT_MAX_CONCURRENT_REQUESTS, 1, MAX_CONCURRENCY_LIMIT),
                environment.getOrDefault(GATEWAY_TOKEN, ""),
                Duration.ofMillis(parseInteger(environment, ROUTE_POLL_MS,
                        DEFAULT_ROUTE_POLL_MS, MIN_ROUTE_POLL_MS, MAX_ROUTE_POLL_MS)),
                parseBalancing(environment.get(BALANCING)),
                parseHealth(environment),
                parseRateLimit(environment)
        );
    }

    // ========================================================
    // Rate limits
    // ========================================================

    static RateLimitSettings parseRateLimit(Map<String, String> environment) {

        RateLimitPolicy defaults = DEFAULT_RATE_LIMIT.policies().defaultPolicy().orElseThrow();

        int capacity = parseInteger(environment, RATE_CAPACITY,
                defaults.capacity(), 0, RateLimitPolicy.MAX_TOKENS);
        int perSecond = parseInteger(environment, RATE_PER_SECOND,
                defaults.refillTokens(), 1, RateLimitPolicy.MAX_TOKENS);
        int maxKeys = parseInteger(environment, RATE_MAX_KEYS,
                DEFAULT_RATE_LIMIT.maxKeys(), RateLimitSettings.MIN_KEYS, RateLimitSettings.MAX_KEYS);

        Optional<RateLimitPolicy> defaultPolicy = capacity == 0
                ? Optional.empty()
                : Optional.of(RateLimitPolicy.perSecond(capacity, perSecond));

        RateLimitPolicies policies;

        try {
            policies = new RateLimitPolicies(defaultPolicy,
                    RateLimitPolicies.parseOverrides(environment.get(RATE_ROUTES)));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(RATE_ROUTES
                    + " must list project/application=capacity:perSecond or project/application=off");
        }

        return new RateLimitSettings(policies, maxKeys, parseTrustedProxies(environment.get(TRUSTED_PROXIES)));
    }

    static Set<InetAddress> parseTrustedProxies(String value) {

        Set<InetAddress> proxies = new LinkedHashSet<>();

        if (value == null || value.isBlank()) {
            return proxies;
        }

        for (String part : value.split(",", -1)) {
            proxies.add(ClientIdentity.parseLiteral(part).orElseThrow(() -> new IllegalArgumentException(
                    TRUSTED_PROXIES + " must list IP addresses separated by commas")));
        }

        if (proxies.size() > RateLimitSettings.MAX_TRUSTED_PROXIES) {
            throw new IllegalArgumentException(TRUSTED_PROXIES + " must list at most "
                    + RateLimitSettings.MAX_TRUSTED_PROXIES + " addresses");
        }

        return proxies;
    }

    // ========================================================
    // Health probes
    // ========================================================

    static HealthPolicy parseHealth(Map<String, String> environment) {

        int interval = parseInteger(environment, HEALTH_INTERVAL_MS,
                (int) DEFAULT_HEALTH.interval().toMillis(), MIN_HEALTH_INTERVAL_MS, MAX_HEALTH_INTERVAL_MS);
        int timeout = parseInteger(environment, HEALTH_TIMEOUT_MS,
                (int) DEFAULT_HEALTH.timeout().toMillis(), MIN_HEALTH_TIMEOUT_MS, MAX_HEALTH_INTERVAL_MS);
        int failures = parseInteger(environment, HEALTH_FAILURES,
                DEFAULT_HEALTH.failureThreshold(), 1, HealthPolicy.MAX_THRESHOLD);
        int successes = parseInteger(environment, HEALTH_SUCCESSES,
                DEFAULT_HEALTH.recoveryThreshold(), 1, HealthPolicy.MAX_THRESHOLD);

        if (timeout > interval) {
            throw new IllegalArgumentException(
                    HEALTH_TIMEOUT_MS + " must not be greater than " + HEALTH_INTERVAL_MS);
        }

        return new HealthPolicy(Duration.ofMillis(interval), Duration.ofMillis(timeout), failures, successes);
    }

    // ========================================================
    // Balancing
    // ========================================================

    static BalancingMode parseBalancing(String value) {

        if (value == null) {
            return BalancingMode.ROUND_ROBIN;
        }

        try {
            return BalancingMode.fromConfig(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(BALANCING + " must be round-robin or active-backup");
        }
    }

    // ========================================================
    // Gateway token
    // ========================================================

    private static void requireToken(String token) {

        if (token.length() > MAX_TOKEN_LENGTH) {
            throw new IllegalArgumentException(
                    GATEWAY_TOKEN + " must have at most " + MAX_TOKEN_LENGTH + " characters");
        }

        for (int index = 0; index < token.length(); index++) {
            char character = token.charAt(index);
            if (character < 0x21 || character > 0x7e) {
                throw new IllegalArgumentException(
                        GATEWAY_TOKEN + " must contain visible ASCII characters only");
            }
        }
    }

    // ========================================================
    // Listener
    // ========================================================

    static InetAddress parseLoopbackHost(String value) {

        // Only IP literals are accepted, so that no name lookup
        // decides where the gateway listens.
        if (value == null || !(IPV4.matcher(value).matches() || "::1".equals(value))) {
            throw new IllegalArgumentException(
                    HOST + " must be a loopback IP address");
        }

        InetAddress address;

        try {
            address = InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException(HOST + " must be a loopback IP address");
        }

        if (!address.isLoopbackAddress()) {
            throw new IllegalArgumentException(
                    "The gateway listens on a loopback address only");
        }

        return address;
    }

    // ========================================================
    // Control Plane URL
    // ========================================================

    static URI parseControlPlaneUrl(String value) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Control Plane URL is required");
        }

        URI uri;

        try {
            uri = new URI(value);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Invalid Control Plane URL");
        }

        String scheme = uri.getScheme() == null
                ? ""
                : uri.getScheme().toLowerCase(Locale.ROOT);

        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("Control Plane URL must use HTTP or HTTPS");
        }

        String path = uri.getRawPath();

        if (uri.isOpaque()
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || !(path == null || path.isEmpty() || path.equals("/"))) {
            throw new IllegalArgumentException(
                    "Control Plane URL must contain only a scheme, a host and a port");
        }

        if (scheme.equals("http") && !isLoopbackName(uri.getHost())) {
            throw new IllegalArgumentException(
                    "Plain HTTP to the Control Plane is allowed on a loopback address only");
        }

        return URI.create(scheme + "://" + uri.getRawAuthority());
    }

    private static boolean isLoopbackName(String host) {

        String normalized = host.toLowerCase(Locale.ROOT);

        return normalized.equals("localhost")
                || normalized.equals("[::1]")
                || (IPV4.matcher(normalized).matches() && normalized.startsWith("127."));
    }

    // ========================================================
    // Numbers
    // ========================================================

    private static int parseInteger(
            Map<String, String> environment,
            String name,
            int defaultValue,
            int min,
            int max
    ) {

        String value = environment.get(name);

        if (value == null) {
            return defaultValue;
        }

        if (!DIGITS.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }

        int parsed = Integer.parseInt(value);

        requireBetween(name, parsed, min, max);

        return parsed;
    }

    private static void requireBetween(String name, long value, long min, long max) {

        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be between " + min + " and " + max);
        }
    }
}
