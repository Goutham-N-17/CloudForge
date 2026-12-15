package com.cloudforge.gateway;

import com.cloudforge.gateway.config.GatewayConfig;
import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.http.RouteDispatcher;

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

        GatewayServer server;

        try {
            server = start(config.get(), RouteDispatcher.NONE, log);
        } catch (IOException exception) {
            System.err.println("Gateway could not listen on "
                    + config.get().listenAddress() + ": " + exception.getClass().getSimpleName());
            System.exit(EXIT_START_FAILED);
            return;
        }

        CountDownLatch stopped = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.accept("Gateway stopping");
            server.close();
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
