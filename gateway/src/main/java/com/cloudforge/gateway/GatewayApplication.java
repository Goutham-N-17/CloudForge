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
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.limit.ClientIdentity;
import com.cloudforge.gateway.limit.MonotonicClock;
import com.cloudforge.gateway.limit.RateLimiter;
import com.cloudforge.gateway.limit.RateLimitingDispatcher;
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

        BackendRegistry registry = new BackendRegistry();
        ReverseProxy proxy = proxy(config.get(), log);
        Optional<RoutePoller> routes = routes(config.get(), registry, log);
        HealthMonitor health = health(config.get(), registry, log);
        GatewayServer server;

        try {
            server = start(config.get(), rateLimited(config.get(), registry,
                    dispatcher(new LoadBalancer(registry, health, config.get().balancing().newStrategy()), proxy)), log);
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

    static ReverseProxy proxy(GatewayConfig config, Consumer<String> log) {
        return new ReverseProxy(
                config.upstreamConnectTimeout(),
                config.upstreamRequestTimeout(),
                config.maxRequestBodyBytes(),
                new ErrorResponses(Clock.systemUTC()),
                log
        );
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
        return new RateLimitingDispatcher(
                route -> !registry.current().backends(route).isEmpty(),
                config.rateLimit().policies(),
                new RateLimiter(MonotonicClock.SYSTEM, config.rateLimit().maxKeys()),
                new ClientIdentity(config.rateLimit().trustedProxies()),
                new ErrorResponses(Clock.systemUTC()),
                next);
    }

    static RouteDispatcher dispatcher(BackendSelector selector, ReverseProxy proxy) {
        return new ProxyDispatcher(selector, proxy, new ErrorResponses(Clock.systemUTC()));
    }

    static GatewayServer start(
            GatewayConfig config,
            RouteDispatcher dispatcher,
            Consumer<String> log
    ) throws IOException {

        Objects.requireNonNull(config, "Configuration is required");

        GatewayServer server = GatewayServer.start(
                config.listenAddress(),
                config.maxConcurrentRequests(),
                dispatcher,
                new ErrorResponses(Clock.systemUTC()),
                log,
                SHUTDOWN_GRACE
        );

        log.accept("Gateway listening on " + server.address().getAddress().getHostAddress()
                + ":" + server.address().getPort());

        return server;
    }

    static Consumer<String> logTo(PrintStream out) {
        return message -> out.println(Instant.now() + " " + message);
    }
}
