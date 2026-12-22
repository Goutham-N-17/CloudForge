package com.cloudforge.gateway;

import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.ControlPlaneRouteSource;
import com.cloudforge.gateway.backend.RoutePoller;
import com.cloudforge.gateway.balance.LoadBalancer;
import com.cloudforge.gateway.config.GatewayConfig;
import com.cloudforge.gateway.health.HealthMonitor;
import com.cloudforge.gateway.health.HttpHealthProbe;
import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.http.MetricsEndpoint;
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.limit.ClientIdentity;
import com.cloudforge.gateway.limit.MonotonicClock;
import com.cloudforge.gateway.limit.RateLimiter;
import com.cloudforge.gateway.limit.RateLimitingDispatcher;
import com.cloudforge.gateway.metrics.GatewayMetrics;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.proxy.ProxyDispatcher;
import com.cloudforge.gateway.proxy.ReverseProxy;

import java.io.IOException;
import java.io.PrintStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Entry point of the gateway process.
 */
public final class GatewayApplication {

    static final int EXIT_INVALID_CONFIGURATION = 2;
    static final int EXIT_START_FAILED = 3;

    static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(2);

    private GatewayApplication() {
    }

    public static void main(String[] args) throws InterruptedException {

        Consumer<String> log = logTo(System.out);

        Optional<GatewayConfig> config = configure(System.getenv(), System.err);

        if (config.isEmpty()) {
            System.exit(EXIT_INVALID_CONFIGURATION);
            return;
        }

        GatewayMetrics metrics = new GatewayMetrics();
        BackendRegistry registry = new BackendRegistry();
        HealthMonitor health = health(config.get(), registry, log);
        Optional<MetricsEndpoint> endpoint =
                metricsEndpoint(System.getenv(), metrics, registry, health, System.err, log);

        if (endpoint.isEmpty()) {
            health.close();
            System.exit(EXIT_INVALID_CONFIGURATION);
            return;
        }

        ReverseProxy proxy = proxy(config.get(), log, metrics);
        Optional<RoutePoller> routes = routes(config.get(), registry, log);
        GatewayServer server;

        try {
            server = start(config.get(), rateLimited(config.get(), registry,
                    dispatcher(new LoadBalancer(registry, health, config.get().balancing().newStrategy()), proxy,
                            metrics), metrics), log, endpoint, metrics);
        } catch (IOException exception) {
            routes.ifPresent(RoutePoller::close);
            health.close();
            proxy.close();
            System.err.println("Gateway could not listen on "
                    + config.get().listenAddress() + ": " + exception.getClass().getSimpleName());
            System.exit(EXIT_START_FAILED);
            return;
        }

        routes.ifPresent(poller -> poller.start(config.get().routePollInterval()));
        health.start();

        CountDownLatch stopped = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.accept("Gateway stopping");
            routes.ifPresent(RoutePoller::close);
            health.close();
            server.close();
            proxy.close();
            log.accept("Gateway stopped");
            stopped.countDown();
        }, "cloudforge-gateway-shutdown"));

        stopped.await();
    }

    /**
     * Reads the configuration and reports a single line when it is
     * invalid. The message never contains a configured value.
     */
    static Optional<GatewayConfig> configure(Map<String, String> environment, PrintStream err) {

        try {
            return Optional.of(GatewayConfig.fromEnvironment(environment));
        } catch (IllegalArgumentException exception) {
            err.println("Invalid gateway configuration: " + exception.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The metrics endpoint for the monitoring token hash in the
     * environment, or none and a single line when the hash is invalid.
     * The message never contains the configured value.
     */
    static Optional<MetricsEndpoint> metricsEndpoint(
            Map<String, String> environment,
            GatewayMetrics metrics,
            BackendRegistry registry,
            HealthMonitor health,
            PrintStream err,
            Consumer<String> log
    ) {
        try {
            MetricsEndpoint endpoint = MetricsEndpoint.fromEnvironment(
                    environment,
                    inFlight -> metrics.render(registry::current, health::state, () -> inFlight),
                    errors(metrics));

            if (!endpoint.hasToken()) {
                log.accept("No monitoring token is configured; the metrics refuse all requests");
            }

            return Optional.of(endpoint);
        } catch (IllegalArgumentException exception) {
            err.println("Invalid gateway configuration: " + exception.getMessage());
            return Optional.empty();
        }
    }

    static ReverseProxy proxy(GatewayConfig config, Consumer<String> log) {
        return proxy(config, log, new GatewayMetrics());
    }

    static ReverseProxy proxy(GatewayConfig config, Consumer<String> log, GatewayMetrics metrics) {
        return new ReverseProxy(
                config.upstreamConnectTimeout(),
                config.upstreamRequestTimeout(),
                config.maxRequestBodyBytes(),
                errors(metrics),
                log,
                metrics::forwarded
        );
    }

    /** Error responses that count every error they send. */
    static ErrorResponses errors(GatewayMetrics metrics) {
        return new ErrorResponses(Clock.systemUTC(), metrics::error);
    }

    /**
     * The poller of the routes, or none without a gateway token. A
     * gateway without a token has no routes.
     */
    static Optional<RoutePoller> routes(
            GatewayConfig config,
            BackendRegistry registry,
            Consumer<String> log
    ) {
        if (!config.hasGatewayToken()) {
            log.accept("No gateway token is configured; the gateway has no routes");
            return Optional.empty();
        }

        return Optional.of(new RoutePoller(
                new ControlPlaneRouteSource(
                        config.controlPlaneUrl(),
                        config.gatewayToken(),
                        config.upstreamConnectTimeout(),
                        config.upstreamRequestTimeout()),
                registry,
                log));
    }

    /** The monitor that decides which backends may receive requests. */
    static HealthMonitor health(GatewayConfig config, BackendRegistry registry, Consumer<String> log) {
        return new HealthMonitor(registry, new HttpHealthProbe(config.health().timeout()), config.health(), log);
    }

    /**
     * Charges every request of a known route to its client before the
     * next dispatcher, as the rate limit settings say.
     */
    static RouteDispatcher rateLimited(GatewayConfig config, BackendRegistry registry, RouteDispatcher next) {
        return rateLimited(config, registry, next, new GatewayMetrics());
    }

    static RouteDispatcher rateLimited(
            GatewayConfig config,
            BackendRegistry registry,
            RouteDispatcher next,
            GatewayMetrics metrics
    ) {
        return new RateLimitingDispatcher(
                route -> !registry.current().backends(route).isEmpty(),
                config.rateLimit().policies(),
                new RateLimiter(MonotonicClock.SYSTEM, config.rateLimit().maxKeys()),
                new ClientIdentity(config.rateLimit().trustedProxies()),
                errors(metrics),
                next);
    }

    static RouteDispatcher dispatcher(BackendSelector selector, ReverseProxy proxy) {
        return dispatcher(selector, proxy, new GatewayMetrics());
    }

    static RouteDispatcher dispatcher(BackendSelector selector, ReverseProxy proxy, GatewayMetrics metrics) {
        return new ProxyDispatcher(selector, proxy, errors(metrics));
    }

    static GatewayServer start(
            GatewayConfig config,
            RouteDispatcher dispatcher,
            Consumer<String> log
    ) throws IOException {
        return start(config, dispatcher, log, Optional.empty(), new GatewayMetrics());
    }

    static GatewayServer start(
            GatewayConfig config,
            RouteDispatcher dispatcher,
            Consumer<String> log,
            Optional<MetricsEndpoint> metricsEndpoint,
            GatewayMetrics metrics
    ) throws IOException {

        Objects.requireNonNull(config, "Configuration is required");

        GatewayServer server = GatewayServer.start(
                config.listenAddress(),
                config.maxConcurrentRequests(),
                dispatcher,
                errors(metrics),
                log,
                SHUTDOWN_GRACE,
                metricsEndpoint
        );

        log.accept("Gateway listening on " + server.address().getAddress().getHostAddress()
                + ":" + server.address().getPort());

        return server;
    }

    static Consumer<String> logTo(PrintStream out) {
        return message -> out.println(Instant.now() + " " + message);
    }
}
