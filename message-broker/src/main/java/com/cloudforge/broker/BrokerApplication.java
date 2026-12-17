package com.cloudforge.broker;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.config.BrokerConfig;
import com.cloudforge.broker.http.ApiDispatcher;
import com.cloudforge.broker.http.BrokerApi;
import com.cloudforge.broker.http.BrokerServer;
import com.cloudforge.broker.http.ErrorResponses;
import com.cloudforge.broker.http.TopicResource;
import com.cloudforge.broker.storage.StorageException;
import com.cloudforge.broker.storage.StorageRoot;
import com.cloudforge.broker.topic.TopicRegistry;

import java.io.IOException;
import java.io.PrintStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Entry point of the broker process.
 *
 * <p>The broker reads its configuration, locks its data directory,
 * reads its topics and then listens. Invalid configuration ends the process with exit
 * code 2 before anything is opened; storage that cannot be used or a
 * listener that cannot be bound end it with exit code 3. On SIGTERM
 * the listener stops first and the data directory is released last.
 */
public final class BrokerApplication {

    static final int EXIT_INVALID_CONFIGURATION = 2;
    static final int EXIT_START_FAILED = 3;

    static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(2);

    private BrokerApplication() {
    }

    public static void main(String[] args) throws InterruptedException {

        Consumer<String> log = logTo(System.out);

        Optional<BrokerConfig> config = configure(System.getenv(), System.err);

        if (config.isEmpty()) {
            System.exit(EXIT_INVALID_CONFIGURATION);
            return;
        }

        StorageRoot storage;
        TopicRegistry topics;

        try {
            storage = openStorage(config.get(), log);
        } catch (StorageException exception) {
            System.err.println("Broker storage could not be opened: " + exception.getMessage());
            System.exit(EXIT_START_FAILED);
            return;
        }

        try {
            topics = openTopics(config.get(), storage, log);
        } catch (StorageException exception) {
            storage.close();
            System.err.println("Broker storage could not be opened: " + exception.getMessage());
            System.exit(EXIT_START_FAILED);
            return;
        }

        BrokerServer server;

        try {
            server = start(config.get(), api(topics), log);
        } catch (IOException exception) {
            storage.close();
            System.err.println("Broker could not listen on "
                    + config.get().listenAddress() + ": " + exception.getClass().getSimpleName());
            System.exit(EXIT_START_FAILED);
            return;
        }

        CountDownLatch stopped = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.accept("Broker stopping");
            server.close();
            storage.close();
            log.accept("Broker stopped");
            stopped.countDown();
        }, "cloudforge-broker-shutdown"));

        stopped.await();
    }

    /**
     * Reads the configuration and reports a single line when it is
     * invalid. The message never contains a configured value.
     */
    static Optional<BrokerConfig> configure(Map<String, String> environment, PrintStream err) {

        try {
            return Optional.of(BrokerConfig.fromEnvironment(environment));
        } catch (IllegalArgumentException exception) {
            err.println("Invalid broker configuration: " + exception.getMessage());
            return Optional.empty();
        }
    }

    static StorageRoot openStorage(BrokerConfig config, Consumer<String> log) throws StorageException {

        StorageRoot storage = StorageRoot.open(config.dataDirectory());

        log.accept("Broker storage locked, sync policy " + config.sync().configName());

        if (!config.hasAdmin()) {
            log.accept("No administrator token hash is configured; topics cannot be created");
        }

        if (config.clients().isEmpty()) {
            log.accept("No client is configured; records cannot be published or read");
        }

        return storage;
    }

    /**
     * Reads the topics of the locked storage. The log names counts
     * only, never topic names of clients that are not configured.
     */
    static TopicRegistry openTopics(BrokerConfig config, StorageRoot storage, Consumer<String> log)
            throws StorageException {

        TopicRegistry topics = TopicRegistry.open(
                storage, config.limits(), config.clients().keySet(), Clock.systemUTC(), log);

        log.accept("Topics loaded: " + topics.topicCount() + " topics with "
                + topics.totalPartitions() + " partitions");

        long withoutOwner = topics.topicsWithoutConfiguredOwner();

        if (withoutOwner > 0) {
            log.accept(withoutOwner + " topics belong to clients that are not configured");
        }

        return topics;
    }

    /** The API resources of the broker. */
    static ApiDispatcher api(TopicRegistry topics) {
        return new BrokerApi(List.of(new TopicResource(topics, new ErrorResponses(Clock.systemUTC()))));
    }

    static BrokerServer start(BrokerConfig config, ApiDispatcher dispatcher, Consumer<String> log)
            throws IOException {

        Objects.requireNonNull(config, "Configuration is required");

        BrokerServer server = BrokerServer.start(
                config.listenAddress(),
                config.limits().maxConcurrentRequests(),
                new BrokerAuthenticator(config.adminTokenHash(), config.clients()),
                dispatcher,
                new ErrorResponses(Clock.systemUTC()),
                log,
                SHUTDOWN_GRACE
        );

        log.accept("Broker listening on " + server.address().getAddress().getHostAddress()
                + ":" + server.address().getPort());

        return server;
    }

    static Consumer<String> logTo(PrintStream out) {
        return message -> out.println(Instant.now() + " " + message);
    }
}
